"""Verify a WingShelf Beta candidate from original Actions ZIPs. No write API."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import zipfile

REPO = "Tintos-ui/WingShelf"
URL = "https://github.com/" + REPO
JOBS = {
    "Core tests and plugin package": "core",
    "Android host tests and build": "android",
    "Android 17 · Galaxy A56 display profile": "device",
    "Browser flows and visual regression": "browser",
    "Catalog and media performance": "performance",
    "Release checklist and independent evidence audit": "audit",
}
ARCHIVES = {"core-verification", "android-verification", "device-37",
            "browser", "performance", "release-review"}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def api(path):
    return json.loads(subprocess.check_output([
        "curl", "-q", "-fsS", "--retry", "2", "--max-time", "45",
        "https://api.github.com/repos/" + REPO + "/" + path]))


def check_run(run, number, sha):
    require(run["id"] == number and run["run_attempt"] == 1
            and run["event"] in ("push", "workflow_dispatch")
            and run["path"] == ".github/workflows/test-lab.yml"
            and (run.get("head_repository") or {}).get("full_name") == REPO
            and run["head_sha"] == sha and run["status"] == "completed"
            and run["conclusion"] == "success", "Wrong or incomplete run. Use a fresh full run.")


def check_refs(sha, branch, tag, published):
    if published:
        require(tag == sha, "Published tag differs from the reviewed commit")
    else:
        require(branch == sha and tag is None, "Beta head moved or tag already exists")


def unpack(path, digest, root):
    with path.open("rb") as data:
        require("sha256:" + hashlib.file_digest(data, "sha256").hexdigest() == digest,
                "Archive digest mismatch: " + path.name)
        with zipfile.ZipFile(data) as archive:
            entries = archive.infolist()
            require(len(entries) == len(set(archive.namelist())) and
                    sum(i.file_size for i in entries) <= 512 * 1024**2, "Duplicate or oversized ZIP")
            for entry in entries:
                parts = entry.filename.rstrip("/").split("/")
                require(entry.filename == entry.orig_filename and "\\" not in entry.filename
                        and all(part not in ("", ".", "..") for part in parts)
                        and stat.S_IFMT(entry.external_attr >> 16) in (0, stat.S_IFREG, stat.S_IFDIR),
                        "Unsafe archive member")
            root.mkdir()
            archive.extractall(root)


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def verify(args):
    sha, number = args.sha, args.run
    require(re.fullmatch("[0-9a-f]{40}", sha) and git("rev-parse", "HEAD") == sha
            and not git("status", "--porcelain"), "Use a clean checkout at the exact SHA")
    version = json.loads(Path("plugins/mobile-connect/manifest.json").read_text())["version"]
    require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version), "Invalid version")
    tag = "refs/tags/v" + version
    refs = {ref: value for value, ref in (line.split() for line in
            git("ls-remote", URL + ".git", "refs/heads/release/beta", tag, tag + "^{}").splitlines())}
    check_refs(sha, refs.get("refs/heads/release/beta"), refs.get(tag + "^{}", refs.get(tag)), args.published)
    route = f"actions/runs/{number}"
    run = api(route)
    check_run(run, number, sha)
    jobs = api(route + "/jobs")
    require(jobs["total_count"] == len(jobs["jobs"]) == len(JOBS)
            and {j["name"] for j in jobs["jobs"]} == set(JOBS)
            and all(j["conclusion"] == "success" and j["head_sha"] == sha
                    and j["run_attempt"] == 1 for j in jobs["jobs"]), "Incomplete job set")
    results = {JOBS[j["name"]]: j["conclusion"] for j in jobs["jobs"]}
    results.pop("audit")
    data = api(route + "/artifacts")
    items = data["artifacts"]
    require(data["total_count"] == len(items) == len(ARCHIVES)
            and {a["name"] for a in items} == ARCHIVES, "Wrong artifact set")
    out = args.out.resolve()
    require(not out.is_relative_to(Path.cwd()), "Keep evidence outside the checkout")
    out.mkdir()
    for item in items:
        origin = item["workflow_run"]
        require(not item["expired"] and origin["id"] == number and origin["head_sha"] == sha
                and origin["head_repository_id"] == run["repository"]["id"], "Wrong artifact origin")
        name = item["name"]
        unpack(args.archives / (name + ".zip"), item["digest"], out / name)
    (out / "provenance.json").write_text(json.dumps(dict(run=number, sha=sha, jobs=results,
        artifacts={a["name"]: [a["id"], a["digest"]] for a in items}), indent=2))
    review = out / "release-review"
    target = out / "rechecked"
    shutil.copytree(review, target)
    env = dict(os.environ, GITHUB_SHA=sha, LAB_JOBS=json.dumps(results))
    env.pop("GITHUB_STEP_SUMMARY", None)
    subprocess.run([sys.executable, "scripts/ci/lab_audit.py", out, target], env=env, check=True)
    audit = json.loads((target / "audit.json").read_text())
    require(audit["status"] == "passed" and audit == json.loads((review / "audit.json").read_text()),
            "Independent audit differs")
    apk = out / "android-verification/apps/mobile-viewer/app/build/outputs/apk/release/app-release-unsigned.apk"
    plugin = out / "core-verification/dist" / f"WingShelf-Connect-v{version}.eagleplugin"
    for path in (apk, plugin):
        print(hashlib.sha256(path.read_bytes()).hexdigest(), path.relative_to(out))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("sha")
    parser.add_argument("run", type=int)
    parser.add_argument("archives", type=Path)
    parser.add_argument("out", type=Path)
    parser.add_argument("--published", action="store_true", help="Check a released tag instead of a pending Beta")
    verify(parser.parse_args())
