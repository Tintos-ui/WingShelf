"""Read-only post-signing verification. Run from a reviewed release checkout."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[2]
PLUGIN = ROOT / "plugins/mobile-connect"
# Public certificate from the v0.8.9 APK. Android requires the same certificate on upgrade.
CERTIFICATE = "cbf671c2f47762e45c7231cacec1ad9690dc4dc6abbdf7bb876e046c1affc022"
MIB = 1024 * 1024


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def read(path, limit):
    require(not path.is_symlink() and path.is_file() and 0 < path.stat().st_size <= limit,
            f"Missing, linked or oversized asset {path.name}")
    return path.read_bytes()


def unique(pairs):
    result = dict(pairs)
    require(len(result) == len(pairs), "Duplicate JSON property")
    return result


def decode(raw):
    return json.loads(raw, object_pairs_hook=unique)


def checksums(text, names):
    entries = {}
    for line in text.splitlines():
        match = re.fullmatch(r"([0-9a-f]{64}) [ *](.+)", line)
        require(match and match[2] not in entries, "Invalid or duplicate checksum line")
        entries[match[2]] = match[1]
    require(set(entries) == set(names), "Checksum list must cover exactly the four release assets")
    return entries


def run(*args, data=None):
    return subprocess.run(args, input=data, capture_output=True, timeout=60, check=True).stdout


def verify_envelope(package, envelope, public_key):
    require(set(envelope) == {"manifest", "signature"} and
            set(package) == {"manifest", "signature", "desktop", "apk"} and
            all(package[k] == v for k, v in envelope.items()), "Signed envelopes differ")
    raw = base64.b64decode(envelope["manifest"], validate=True)
    signature = base64.b64decode(envelope["signature"], validate=True)
    with tempfile.TemporaryDirectory() as work:
        key, sig = Path(work) / "public.pem", Path(work) / "signature.bin"
        key.write_bytes(public_key)
        sig.write_bytes(signature)
        run("openssl", "dgst", "-sha256", "-verify", key, "-signature", sig, data=raw)
    return decode(raw)


def verify_plugin(path, signed):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)) and set(names) == set(signed), "Plugin file list differs")
        for entry in archive.infolist():
            name = entry.filename
            data = base64.b64decode(signed[name], validate=True)
            require(entry.file_size == len(data) and archive.read(entry) == data,
                    f"Signed plugin file differs from ZIP at {name}")
            source = (PLUGIN / name).resolve()
            require(PLUGIN in source.parents and source.is_file() and source.read_bytes() == data,
                    f"Signed plugin file differs from checkout at {name}")


def reproduce_plugin(path):
    # The signed update binds unpacked files. Rebuild independently to cover ZIP metadata
    # and detect missing source entries even if the unsigned checksum list was regenerated.
    with tempfile.TemporaryDirectory() as work:
        root = Path(work)
        script = root / "scripts/package_plugin.py"
        script.parent.mkdir()
        script.write_bytes((ROOT / "scripts/package_plugin.py").read_bytes())
        (root / "plugins").mkdir()
        (root / "plugins/mobile-connect").symlink_to(PLUGIN, target_is_directory=True)
        run(sys.executable, script)
        require((root / "dist" / path.name).read_bytes() == path.read_bytes(),
                "Plugin ZIP differs from deterministic checkout build")


def verify_apk(apk, tools, public_key, manifest):
    signing = run(tools / "apksigner", "verify", "--verbose", "--print-certs", apk).decode()
    key_der = run("openssl", "pkey", "-pubin", "-outform", "DER", data=public_key)
    for line in ("Number of signers: 1", f"Signer #1 certificate SHA-256 digest: {CERTIFICATE}",
                 f"Signer #1 public key SHA-256 digest: {digest(key_der)}"):
        require(line in signing.splitlines(), "APK signer differs from the original release identity")
    run(tools / "zipalign", "-c", "4", apk)
    info = run(tools / "aapt", "dump", "badging", apk).decode()
    fields = dict(re.findall(r"(\w+)='([^']*)'", info.splitlines()[0]))
    require(fields.get("name") == manifest["packageId"] and
            fields.get("versionName") == manifest["version"] and
            fields.get("versionCode") == str(manifest["versionCode"]), "APK metadata mismatch")
    require("application-debuggable" not in info.splitlines(), "Debuggable release APK")


def verify(directory, channel, tools):
    plugin = decode((PLUGIN / "manifest.json").read_bytes())
    version = plugin["version"]
    require(re.fullmatch(r"\d+\.\d+\.\d+", version), "Invalid checkout version")
    prefix = f"WingShelf-v{version}"
    apk = prefix + ".apk"
    desktop = f"WingShelf-Connect-v{version}.eagleplugin"
    update = prefix + ".emcupdate"
    standalone = prefix + ".update.json"
    sizes = {apk: 24 * MIB, desktop: 16 * MIB, update: 64 * MIB, standalone: 16384}
    sums = checksums(read(directory / "SHA256SUMS.txt", 4096).decode(), sizes)
    files = {name: read(directory / name, limit) for name, limit in sizes.items()}
    for name in sizes:
        require(digest(files[name]) == sums[name], f"Checksum mismatch for {name}")

    # Exercise the actual desktop verifier, including its allowlist and signed payload checks.
    # Load code from the reviewed checkout only, never from supplied packages.
    public_key = run("node", "-e", """
        const updater = require(process.argv[1]);
        updater.verifyPackage(require('node:fs').readFileSync(0));
        process.stdout.write(updater.PUBLIC_KEY);
    """, PLUGIN / "js/updates.cjs", data=files[update])
    package = decode(files[update])
    manifest = verify_envelope(package, decode(files[standalone]), public_key)
    android = ET.parse(ROOT / "apps/mobile-viewer/app/src/main/AndroidManifest.xml").getroot()
    ns = "{http://schemas.android.com/apk/res/android}"
    require(manifest["version"] == version == android.attrib[ns + "versionName"] and
            manifest["versionCode"] == int(android.attrib[ns + "versionCode"]) and
            manifest["pluginId"] == plugin["id"] and manifest["packageId"] == android.attrib["package"] and
            manifest["channel"] == channel, "Version, identity or channel mismatch")
    require(files[apk] == base64.b64decode(package["apk"], validate=True), "Signed APK differs from asset")
    verify_plugin(directory / desktop, decode(base64.b64decode(package["desktop"], validate=True)))
    reproduce_plugin(directory / desktop)
    verify_apk(directory / apk, tools, public_key, manifest)
    return {"schema": 1, "status": "passed", "version": version, "channel": channel,
            "versionCode": manifest["versionCode"], "certificateSha256": CERTIFICATE,
            "sha256": sums, "checks": ["checksums", "desktopVerifier", "manifestSignature",
                                       "pluginContents", "pluginRebuild", "apkIdentity", "apkSignature", "alignment"]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="Directory holding the five release assets")
    parser.add_argument("--channel", choices=("stable", "beta"), required=True)
    sdk = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    parser.add_argument("--tools", type=Path, default=Path(sdk) / "build-tools/35.0.0" if sdk else None)
    args = parser.parse_args()
    if args.tools is None:
        parser.error("Set ANDROID_HOME or specify --tools")
    try:
        print(json.dumps(verify(args.directory, args.channel, args.tools), indent=2))
    except subprocess.CalledProcessError as error:
        parser.exit(1, f"Release check failed in {Path(error.cmd[0]).name} (exit {error.returncode})\n")
    except (OSError, ValueError, KeyError, TypeError, zipfile.BadZipFile, subprocess.TimeoutExpired) as error:
        parser.exit(1, f"Release check failed: {error}\n")


if __name__ == "__main__":
    main()
