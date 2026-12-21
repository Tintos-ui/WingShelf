"""Check release version consistency without modifying or signing artifacts."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
plugin = ROOT / "plugins/mobile-connect"
app = ROOT / "apps/mobile-viewer/app"
version = json.loads((plugin / "manifest.json").read_text())["version"]
assert re.fullmatch(r"\d+\.\d+\.\d+", version), version
for path in (plugin / "package.json", plugin / "viewer/package.json"):
    assert json.loads(path.read_text())["version"] == version, path
manifest = ET.parse(app / "src/main/AndroidManifest.xml").getroot()
ns = "{http://schemas.android.com/apk/res/android}"
assert manifest.attrib[ns + "versionName"] == version
code = manifest.attrib[ns + "versionCode"]
gradle = (app / "build.gradle").read_text()
assert re.search(r"\bversionName\s+['\"]([^'\"]+)['\"]", gradle).group(1) == version
assert re.search(r"\bversionCode\s+(\d+)", gradle).group(1) == code
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--aapt", type=Path)
parser.add_argument("apk", nargs="*", type=Path)
args = parser.parse_args()
for apk in args.apk:
    if args.aapt is None:
        parser.error("--aapt is required for APK verification")
    info = subprocess.check_output([str(args.aapt), "dump", "badging", str(apk)], text=True)
    package = info.splitlines()[0]
    assert f"name='{manifest.attrib['package']}'" in package, package
    assert f"versionName='{version}'" in package and f"versionCode='{code}'" in package, package
    print(f"APK matches: {apk.name}")
print(f"Version consistency: {version} ({code})")
