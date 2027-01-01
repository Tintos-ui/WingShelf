"""Resolve the newest eligible ancestor and require an independent release-plan pin."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from xml.etree import ElementTree

APP = "apps/mobile-viewer/app/"
PACKAGE = "de.eaglemobile.viewer"


def validate(scope, current, actual):
    expected = (scope["from"], scope["fromCommit"], scope["fromCode"])
    if actual != expected or actual[2] >= current or not re.fullmatch("[0-9a-f]{40}", actual[1]):
        raise ValueError(f"Public predecessor mismatch: plan {expected}, Git {actual}, candidate {current}")
    return actual


def resolve(scope, current):
    def git(*args):
        return subprocess.check_output(["git", *args], text=True).strip()
    android = "{http://schemas.android.com/apk/res/android}"
    for tag in git("tag", "--merged", "HEAD", "--sort=-version:refname").splitlines():
        if not re.fullmatch(r"v\d+\.\d+\.\d+", tag):
            continue
        sha = git("rev-parse", "refs/tags/" + tag + "^{commit}")
        gradle = git("show", sha + ":" + APP + "build.gradle")
        code = int(re.search(r"(?m)^\s*versionCode (\d+)", gradle)[1])
        if code >= current:
            continue
        manifest = ElementTree.fromstring(git("show", sha + ":" + APP + "src/main/AndroidManifest.xml"))
        if (manifest.get("package") != PACKAGE or manifest.get(android+"versionCode") != str(code)
                or manifest.get(android+"versionName") != tag[1:]
                or re.search(r"""versionName ['"]([^'"]+)""", gradle)[1] != tag[1:]):
            raise ValueError("Previous manifest/Gradle/tag mismatch")
        return validate(scope, current, (tag, sha, code))
    raise ValueError("No eligible previous release. Fetch full history.")


def packaged(badging, tag, code):
    expected = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{tag[1:]}'"
    if not badging.startswith(expected):
        raise ValueError("Previous APK differs from pinned package/version")


def audit(scope, current, evidence):
    tag, commit, code = resolve(scope, current)
    packaged(evidence["packageLine"], tag, code)
    digest = evidence["sha256"]
    if (not re.fullmatch("[0-9a-f]{64}", digest) or digest != evidence["installedSha256"]
            or evidence["commit"] != commit):
        raise ValueError("Previous APK install proof differs from build")


if __name__ == "__main__":
    from lab_report import plan
    scope, current = plan(), int(sys.argv[1])
    tag, commit, code = resolve(scope, current)
    if len(sys.argv) == 2:
        print(tag, commit)
    else:
        apk = Path(sys.argv[2])
        aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0/aapt"
        line = subprocess.check_output([aapt, "dump", "badging", apk], text=True).splitlines()[0]
        proof = dict(commit=commit, packageLine=line, sha256=hashlib.sha256(apk.read_bytes()).hexdigest(),
                     installedSha256=sys.argv[3])
        audit(scope, current, proof)
        print(json.dumps(proof))
