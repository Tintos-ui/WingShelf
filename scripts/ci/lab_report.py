"""Build the full per-test checklist from raw evidence, including incomplete runs."""
import argparse
import json
import os
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
PLUGIN = ROOT / "plugins/mobile-connect"
PROFILES = ("34", "35")
BROWSER = ("portrait", "compact", "landscape", "search-history", "inline-edit",
           "media", "trash", "visual-negative-control")
DEVICE = ("pairing", "live", "offline", "upgrade", "retention", "local-trash")
METRICS = ("catalog", "firstPage", "filter", "preview", "sync", "memory")
JOBS = ("core", "android", "device", "browser", "performance")


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def plan():
    version = read(PLUGIN / "manifest.json")["version"]
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        raise ValueError("Invalid version")
    data = read(ROOT / "test-lab/versions" / f"{version}.json")
    if data["version"] != version or not data["features"] or not re.fullmatch(r"v\d+\.\d+\.\d+", data["from"]):
        raise ValueError("Provide the release scope, feature evidence and previous release tag")
    return data


def collect(folder, sha, jobs):
    rows, warnings, features = [], [], []

    def add(group, title, passed, evidence):
        rows.append(dict(group=group, title=title, passed=bool(passed), evidence=evidence))

    def section(group, callback):
        try:
            callback()
        except (OSError, ValueError, KeyError, TypeError, ET.ParseError, AttributeError) as err:
            add(group, "Missing or invalid evidence", False, str(err)[:240])

    def node():
        core = folder / "core-verification/test-lab-results"
        for tc in ET.parse(core / "node.xml").iter("testcase"):
            filename = Path(tc.attrib["file"]).name
            add("node:" + filename, tc.attrib["name"], not len(tc), "node.xml")
        for case in re.finditer(r"^(test_\w+) \(([^)]+)\) \.\.\. (.+)$",
                                (core / "lab-tests.log").read_text(), re.M):
            add("lab:" + case[1], case[1], case[3] == "ok", "lab-tests.log")
        for log, marker in [("assets", "viewer assets match"), ("versions", "Version consistency"),
                            ("plugin-sha256", ".eagleplugin")]:
            add("core:" + log, marker, marker in (core / (log + ".log" if log != "plugin-sha256"
                else log + ".txt")).read_text(), log)

    def android():
        android = folder / "android-verification/test-lab-results"
        log = (android / "android-host.log").read_text().splitlines()
        for suite in sorted((ROOT / "apps/mobile-viewer/test").glob("*Test.java")):
            add("java:" + suite.stem, suite.stem, f"PASS: {suite.stem}" in log, "android-host.log")
        for name in ("app-debug.apk", "app-release-unsigned.apk"):
            add("apk:" + name, "Build and verify " + name,
                "APK matches: " + name in (android / "apk-versions.log").read_text(), "apk-versions.log")

    def browser():
        data = read(folder / "browser/browser.json")
        for key in BROWSER:
            hits = [x for x in data["checks"] if x["id"] == key]
            add("browser:" + key, key, len(hits) == 1 and hits[0]["status"] == "passed", "browser.json")
            for hit in hits:
                for scene, result in hit.get("comparisons", {}).items():
                    add(f"visual:{key}/{scene}", f"{key} {scene} · {result['changed']} pixels changed",
                        result["match"] is True, f"{key}-{scene}-diff.png")

    def device(profile):
        data = read(folder / f"device-{profile}/device.json")
        for key in DEVICE:
            add("device:" + key, f"API {profile} · {key}", data["checks"].get(key) is True,
                f"device-{profile}/device.json")

    def performance():
        data = read(folder / "performance/performance.json")
        warnings.extend(data["warnings"])
        for key in METRICS:
            metric = data["metrics"][key]
            add("performance:" + key, f"{metric['label']} · {metric['candidate']['median']} {metric['unit']}",
                data["status"] == "passed", "performance.json")

    for job in JOBS:
        add("job:" + job, job, jobs.get(job) == "success", str(jobs.get(job, "missing")))
    for name, run in [("core", node), ("android", android), ("browser", browser),
                      ("performance", performance)]:
        section(name, run)
    for api in PROFILES:
        section("device-" + api, lambda: device(api))

    def scope():
        for feature in plan()["features"]:
            missing = []
            for group in feature["tests"]:
                matches = [r for r in rows if r["group"] == group]
                if not matches or not all(r["passed"] for r in matches) or (
                        group.startswith("device:") and len(matches) != len(PROFILES)):
                    missing.append(group)
            features.append({**feature, "missing": missing})
            add("feature", feature["name"], bool(feature["tests"]) and not missing,
                ", ".join(feature["tests"]))

    section("scope", scope)
    return dict(schema=1, sha=sha, version=read(PLUGIN / "manifest.json")["version"], rows=rows,
                warnings=warnings, features=features, physicalAcceptance="pending")


def line(text):
    return " ".join(str(text).replace("<", "&lt;").replace(">", "&gt;").split())


def render(report):
    result = [f"# WingShelf {report['version']} · full test checklist", "", f"Commit `{report['sha']}`",
              "", "Read with audit.json for the same commit. Only a passed audit qualifies the evidence.", ""]
    for row in report["rows"]:
        result.append(f"- [{'x' if row['passed'] else ' '}] **{line(row['group'])}** · "
                      f"{line(row['title'])} ({line(row['evidence'])})")
    result += ["", "## Advisory performance findings", ""]
    measured = any(r["group"].startswith("performance:") and r["passed"] for r in report["rows"])
    result += ["- " + line(w) for w in report["warnings"]] or [
        "No threshold exceeded." if measured else "Performance evidence unavailable."]
    result += ["", "## Separate release and device steps", "",
               "- [ ] Review the approved feature scope, UI changes and performance warnings.",
               "- [ ] Verify the five signed assets in the controlled release environment.",
               "- [ ] Obtain explicit publication approval. Record physical acceptance separately."]
    return "\n".join(result) + "\n"


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("evidence", type=Path)
    p.add_argument("out", type=Path)
    args = p.parse_args()
    args.out.mkdir(exist_ok=True, parents=True)
    data = collect(args.evidence, os.environ["GITHUB_SHA"], json.loads(os.environ["LAB_JOBS"]))
    (args.out / "report.json").write_text(json.dumps(data, indent=2) + "\n")
    (args.out / "full-checklist.md").write_text(render(data))
    print("Checklist rows", len(data["rows"]))
