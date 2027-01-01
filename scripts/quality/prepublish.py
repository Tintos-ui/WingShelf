"""Read-only Beta gate. Run from the root of the reviewed candidate checkout."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

from evidence import URL, git, require


def check_receipt(data, digest, sha, assets):
    require(hashlib.sha256(data).hexdigest() == digest, "Signing receipt digest differs")
    report = data.decode().splitlines()
    commits = [line for line in report if line.startswith("[Commit ")]
    require(re.fullmatch('[0-9a-f]{40}', sha) and len(commits) == 1 and
            commits[0].startswith(f"[Commit {sha}]({URL}/commit/{sha})"), "Signing commit differs")
    files = list(assets.iterdir())
    require(len(files) == 5, "Expected five verified assets")
    for path in files:
        require(path.is_file() and not path.is_symlink(), "Unexpected asset type")
        prefix = f"| {path.name} |"
        rows = [line for line in report if line.startswith(prefix)]
        content = path.read_bytes()
        require(rows == [f"{prefix} {len(content)} | {hashlib.sha256(content).hexdigest()} |"],
                f"Receipt mismatch for {path.name}")


def check_remote(sha, version):
    require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version), "Invalid version")
    branch, tag = "refs/heads/release/beta", "refs/tags/v" + version
    peeled = tag + "^{}"
    refs = {}
    for line in git("ls-remote", URL + ".git", branch, tag, peeled).splitlines():
        oid, ref = line.split("\t")
        require(ref in (branch, tag, peeled) and ref not in refs and
                re.fullmatch("[0-9a-f]{40}", oid), "Ambiguous remote refs")
        refs[ref] = oid
    require(refs.get(branch) == sha, "Remote Beta head differs")
    require(tag in refs and refs.get(peeled, refs.get(tag)) == sha, "Missing or wrong remote tag target")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("sha")
    parser.add_argument("assets", type=Path)
    parser.add_argument("receipt", type=Path)
    parser.add_argument("receipt_sha256")
    args = parser.parse_args()
    require(git("rev-parse", "HEAD") == args.sha and not git("status", "--porcelain"),
            "Use a clean checkout at the reviewed commit")
    version = json.loads(Path("plugins/mobile-connect/manifest.json").read_text())["version"]
    subprocess.run([sys.executable, "scripts/ci/verify_release.py", str(args.assets),
                    "--channel", "beta"], check=True)
    check_receipt(args.receipt.read_bytes(), args.receipt_sha256, args.sha, args.assets)
    check_remote(args.sha, version)
    print(f"Verified remote Beta and v{version} at {args.sha}")
