"""Cross-check CI package evidence against the checkout without running packaged code."""
import hashlib
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET
import zipfile
import zlib

ROOT = Path(__file__).resolve().parents[2]
PLUGIN = ROOT / "plugins/mobile-connect"
APKS = ("apps/mobile-viewer/app/build/outputs/apk/debug/app-debug.apk",
        "apps/mobile-viewer/app/build/outputs/apk/release/app-release-unsigned.apk")


def require(ok, message):
    if not ok:
        raise ValueError(f"Package audit: {message}")


def verify_files(folder, job, sha, manifest, paths):
    base = folder / f"{job}-verification"
    logs = base / "test-lab-results"
    require((logs / f"{job}.sha").read_text().splitlines() == [sha], f"{job} revision")
    actual = {p.relative_to(base).as_posix() for p in base.rglob("*")
              if p.is_file() and (logs not in p.parents or p.suffix in {".apk", ".eagleplugin"})}
    require(actual == set(paths), f"{job} package inventory")
    # Never open a path supplied by a checksum file.
    expected = [f"{hashlib.sha256((base / p).read_bytes()).hexdigest()}  {p}" for p in paths]
    require((logs / manifest).read_text().splitlines() == expected, manifest)
    return logs


def verify_zip(path, sources, prefix=""):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)) and archive.testzip() is None, f"{path.name} ZIP integrity")
        if prefix:
            require({"AndroidManifest.xml", "classes.dex"}.issubset(names), f"{path.name} APK contents")
        require({n for n in names if n.startswith(prefix)} == set(sources), f"{path.name} entry list")
        for name, source in sources.items():
            require(archive.read(name) == source.read_bytes(), f"{path.name} differs at {name}")


def reject_debug_ai(path):
    with zipfile.ZipFile(path) as apk:
        for name in apk.namelist():
            require(not name.startswith("assets/tagger/"), "debug sample assets in release")
            if re.fullmatch(r"classes[0-9]*\.dex", name):
                data=apk.read(name)
                for component in (b"RunnerLink", b"TaggerLab", b"SampleService"):
                    require(b"Lde/eaglemobile/viewer/"+component+b";" not in data,
                            "debug AI component in release")


def diagnostics(version):
    if version not in ("0.10.4", "0.10.5", "0.10.6", "0.10.7", "0.10.8", "0.10.9", "0.10.10", "0.10.11", "0.10.12", "0.10.13", "0.10.14", "0.10.15", "0.10.16", "0.10.17", "0.10.18", "0.10.19", "0.10.20", "0.10.21", "0.10.22", "0.10.23", "0.10.24", "0.10.25", "0.10.26", "0.10.27", "0.10.28", "0.10.29", "0.10.30", "0.10.31", "0.10.32", "0.10.33", "0.10.34", "0.10.35", "0.10.36", "0.10.37", "0.10.38", "0.10.39", "0.10.40", "0.10.41", "0.10.42", "0.10.43", "0.10.44", "0.10.45", "0.10.46", "0.10.47", "0.10.48", "0.10.49", "0.10.50", "0.10.51", "0.10.52", "0.10.53", "0.10.54"):
        return {}
    return {"assets/diagnostics/" + name: ROOT / "apps/mobile-viewer/app/src/main/assets/diagnostics" / name
            for name in ("avc.mp4", "hevc.mp4", "vp9.webm", "av1.mkv", "pulse.gif")}


def audit(folder, sha, version):
    try:
        require(json.loads((PLUGIN / "manifest.json").read_text()).get("version") == version and
                re.fullmatch(r"\d+\.\d+\.\d+", version), "plugin version")
        plugin = f"dist/WingShelf-Connect-v{version}.eagleplugin"
        core = verify_files(folder, "core", sha, "plugin-sha256.txt", [plugin])
        android = verify_files(folder, "android", sha, "apk-sha256.txt", APKS)
        patterns = ("index.html", "logo.png", "manifest.json", "style.css", "js/*.js", "js/*.cjs",
                    "viewer/*.mjs", "viewer/*.ps1", "viewer/*.cmd", "viewer/package.json",
                    "viewer/public/**/*", "viewer/vendor/**/*")
        files = {p.relative_to(PLUGIN).as_posix(): p for glob in patterns for p in PLUGIN.glob(glob)
                 if p.is_file()}
        verify_zip(core.parent / plugin, files)
        viewer = {"assets/viewer/" + name.removeprefix("viewer/public/"): p for name, p in files.items()
                  if name.startswith("viewer/public/")}
        require("assets/viewer/index.html" in viewer, "missing viewer")
        fixtures = diagnostics(version)
        for apk in APKS:
            verify_zip(android.parent / apk, {**viewer, **fixtures},
                       ("assets/viewer/", "assets/diagnostics/") if fixtures else "assets/viewer/")

        reject_debug_ai(android.parent / APKS[1])
        attrs = ET.parse(ROOT / "apps/mobile-viewer/app/src/main/AndroidManifest.xml").getroot().attrib
        ns = "{http://schemas.android.com/apk/res/android}"
        require(attrs[ns + "versionName"] == version, "Android version")
        stamp = f"Version consistency: {version} ({attrs[ns + 'versionCode']})"
        require((core / "versions.log").read_text().splitlines() == [stamp], "core versions")
        matches = [f"APK matches: {Path(p).name}" for p in APKS]
        require((android / "apk-versions.log").read_text().splitlines() == matches + [stamp], "APK versions")
        signature = (android / "debug-signature.log").read_text()
        require(re.search(r"^Signer #1 certificate SHA-256 digest: [0-9a-f]{64}$", signature, re.M),
                "debug signature evidence")
    except (OSError, KeyError, RuntimeError, EOFError, zipfile.BadZipFile, zlib.error, ET.ParseError) as err:
        raise ValueError(f"Invalid package evidence: {err}") from err
