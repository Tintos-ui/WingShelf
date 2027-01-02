"""Cross-check raw CI artifacts, jobs and release checklist before handover."""
import argparse
import ast
from collections import Counter
import json
import os
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

import audit_packages
import audit_performance
from audit_screens import audit_browser, require, screenshot, verify_media
from lab_report import ROOT, PLUGIN, BROWSER, DEVICE, JOBS, PROFILES, METRICS, collect, line, read, plan, render, extra_stages, device_checks, BASE_STAGES


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True).strip()


def node_results(folder):
    logs = folder / "core-verification/test-lab-results"
    cases = ET.parse(logs / "node.xml").findall(".//testcase")
    files = {path.relative_to(ROOT).as_posix() for pattern in (
        "test/*.test.mjs", "test/*.test.cjs", "viewer/test/*.test.mjs") for path in PLUGIN.glob(pattern)}
    seen, titles = set(), []
    for case in cases:
        found = [p for p in files if case.get("file", "").endswith("/" + p)]
        require(len(found) == 1 and not len(case) and case.get("name"), "Unknown, skipped or failed Node test")
        seen.add(found[0])
        titles.append(("node:" + Path(found[0]).name, case.get("name")))
    require(seen and seen == files, "Missing Node test files: " + ", ".join(sorted(files - seen)))
    log = (logs / "node.log").read_text()
    for key in ("tests", "pass", "fail", "cancelled", "skipped", "todo"):
        n = len(cases) if key in ("tests", "pass") else 0
        require(re.findall(rf"^ℹ {key} (\d+)$", log, re.M) == [str(n)], "Node totals disagree for " + key)
    require("viewer assets match" in (logs / "assets.log").read_text(), "Viewer asset check missing")
    return titles


def host_results(folder):
    log = (folder / "android-verification/test-lab-results/android-host.log").read_text()
    suites = sorted(p.stem for p in (ROOT / "apps/mobile-viewer/test").glob("*Test.java"))
    require(suites and sorted(re.findall(r"^PASS: (.+)$", log, re.M)) == suites and
            "FAIL:" not in log and f"Host Java suites: {len(suites)}/{len(suites)} passed" in log,
            "Incomplete JVM suite")
    return suites


def lab_results(folder):
    log = (folder / "core-verification/test-lab-results/lab-tests.log").read_text()
    names = [f.name for path in (ROOT / "scripts/ci").glob("test_*.py")
             for f in ast.walk(ast.parse(path.read_text()))
             if isinstance(f, ast.FunctionDef) and f.name.startswith("test_")]
    ok = re.findall(r"^(test_\w+) \([^)]+\) \.\.\. ok$", log, re.M)
    require(names and Counter(ok) == Counter(names) and log.strip().endswith("OK") and
            f"Ran {len(names)} tests in " in log, "Incomplete self-tests")
    return names


def check_logcat(log, api, stages=BASE_STAGES):
    require("FATAL EXCEPTION" not in log and "ANR in " not in log
            and "isn't responding" not in log.replace("’", "'"),
            f"Android app error on API {api}")
    require(log.count("run finished: 1 tests, 0 failed, 0 ignored") == len(stages) and
            all(log.count(f"finished: {stage}(de.eaglemobile.viewer.DeviceLabTest)") == stages.count(stage) for stage in set(stages)),
            f"Missing instrumentation results in logcat on API {api}")
    # Aggregate counts alone can let a repeated later summary hide a lost one.
    # Each method must close in its own runner before another stage starts.
    pending = None
    for row in log.splitlines():
        entry = re.fullmatch(r"(?:I/TestRunner\(\s*(\d+)\): )?"
                             r"(run started: .*|started: .*|finished: (\w+)\(de\.eaglemobile\.viewer\.DeviceLabTest\)|"
                             r"run finished: .*)", row)
        if not entry:
            continue
        pid, event, method = entry.groups()
        if event.startswith("run finished:"):
            require(pending is not None and pending[1] == pid and
                    event == "run finished: 1 tests, 0 failed, 0 ignored",
                    f"Unmatched runner summary on API {api}: {pending}")
            pending = None
        else:
            require(pending is None, f"Missing runner summary on API {api}: {pending}")
            if method:
                pending = (method, pid)
    require(pending is None, f"Missing runner summary on API {api}: {pending}")
    warnings = []
    closing = False
    upgraded_launch = False
    # A standalone library test deliberately releases two WebViews, once on
    # recreation and again when returning to the paired library. Require proof
    # of destroy() completion and end the interval before the next constructor.
    standalone = live_view = released_view = None
    recovered = set()
    system_anrs = {
        "Pixel Launcher": "system launcher",
        "Google SDK Setup": "Google SDK Setup process",
    }
    for row in log.splitlines():
        if "run started:" in row:
            closing = False
            standalone = live_view = released_view = None
            upgraded_launch = False
        if "started: upgradedLive(de.eaglemobile.viewer.DeviceLabTest)" in row:
            upgraded_launch = True
        start = re.search(r"I/TestRunner\(\s*(\d+)\): started: standaloneOffline\(", row)
        if start:
            standalone = start.group(1)
        if "finished:" in row:
            standalone = live_view = released_view = None
            upgraded_launch = False
        lifecycle = re.search(r"I/WingShelfViewer\(\s*(\d+)\): (Creating WebView|WebView destroyed)$", row)
        if lifecycle and lifecycle.group(1) == standalone:
            if lifecycle.group(2) == "Creating WebView":
                live_view, released_view = standalone, None
            elif live_view:
                live_view, released_view = None, standalone
        if "Closing completed WingShelf scenario" in row:
            closing = True
        if "Renderer process" in row and "crash detected" in row:
            process = re.search(r"E/chromium\(\s*(\d+)\): .*crash detected \(code -1\)", row)
            if not closing and process and process.group(1) == released_view:
                released_view = None
                warnings.append(f"API {api} reported a renderer exit after explicit WebView destruction. Inspect logcat.")
            else:
                require(closing, f"WebView renderer failed during interaction on API {api}")
                warnings.append(f"API {api} reported WebView renderer exit during activity teardown. Inspect logcat.")
        if "Cold boot: dismissing " in row:
            match = re.search(r"Cold boot: dismissing (.+) ANR$", row)
            require(upgraded_launch and not closing and match and match[1] in system_anrs
                    and match[1] not in recovered, f"Unexpected ANR dismissal on API {api}")
            recovered.add(match[1])
            warnings.append(f"API {api} recovered from an unresponsive {system_anrs[match[1]]} during startup.")
    return list(dict.fromkeys(warnings))


def feed_evidence(path, api, stages):
    require("feedConnected" in stages and "feedOffline" in stages,
            f"Missing feed scenarios on API {api}")
    for name in ("feed-image", "feed-gif", "feed-video", "feed-landscape", "feed-offline"):
        pic = screenshot(path / f"{name}.png")
        wide = name == "feed-landscape"
        require(pic.width > pic.height if wide else pic.width < pic.height,
                f"Wrong feed orientation API {api} {name}")
        if name == "feed-image":
            verify_media(pic, True)
        elif name == "feed-offline":
            verify_media(pic, True, coast_feed=True)


def reference_display(path, api):
    lines = (path / "display.log").read_text().splitlines()
    require(api == "37" and lines == [
        "API: 37", "Release: 17", "ABI: x86_64",
        "Physical size: 1080x2340", "Physical density: 420",
    ], "Expected Android 17 with the Galaxy A56 display profile")
    revision = (path / "emulator-version.log").read_text().strip()
    require(re.fullmatch(r"Pkg.Revision\s*=\s*[0-9.]+", revision),
            "Missing Android Emulator revision")


def check_control_identity(path, sha):
    require((path / "controls.sha").read_text().splitlines() == [sha], "Different control revision")
    log = (path / "firefox-control.log").read_text().splitlines()
    records = [line for line in log if line.startswith("Firefox image share PID ")]
    first = re.fullmatch(r"Firefox image share PID cold cold ([1-9][0-9]*)", records[0]) if records else None
    require(first and len(records) == 2 and records[1] ==
            f"Firefox image share PID warm {first[1]} {first[1]}", "Missing Firefox process continuity")


def capture_controls(path, direct=False):
    for control in ("VideoTransferTest", "VideoFilesTest"):
        evidence = (path / (control + ".log")).read_text()
        require(evidence.splitlines().count("OK (1 test)") == 1 and "FAILURES" not in evidence,
                "Missing video control " + control)
    imports = (path / "video-control.log").read_text()
    require("Reviewed and saved one MP4 53848 SHA256 918d62d6574a5fc8ae20ab733f27324e8031b325ae66f754702b278add8155b4" in imports
            and "Files picker verified 13379 bytes" in imports, "Missing imported-byte evidence")
    browser = (path / "firefox-control.log").read_text()
    for mode in ("cold", "warm"):
        require("Firefox native share reviewed and byte verified " + mode in browser
                and mode + " all three staged, order verified, no downloads" in browser,
                "Incomplete Firefox handoff " + mode)
    require("Web Share text retained all three URLs" in browser, "Missing Web Share control")
    if direct:
        require([line for line in browser.splitlines() if line.startswith("Firefox: ")] == [
            "Firefox: pinned video URL staged",
            "Firefox: video downloaded, no item committed before review",
            "Firefox: reviewed HTTPS video committed once 13379 3d3e714d6697c291d39d3da11a142d4a95b4fcda231758e79cc7edb4a9b5688d",
        ], "Missing, repeated or invalid Firefox HTTPS video evidence")


def recent_beta(code):
    # Keep the historical baselines for runs before the v0.10.41 tag repair.
    if code > 951:
        raise ValueError("Use pinned predecessor")
    if code == 951:
        return ("v0.10.41", "943")
    if code >= 942:
        return ("v0.10.38", "940")
    if code >= 939:
        return ("v0.10.35", "937")
    raise ValueError("Expected build 939 or later")


def require_capture_phase(extra):
    phases = [(entry["stage"], entry["check"]) for entry in extra if entry["phase"] == "offline"]
    first = ("standaloneOffline", "standalone-offline")
    second = ("captureRestoreOffline", "capture-restore-offline")
    require(phases.count(first) == phases.count(second) == 1 and phases.index(first) + 1 == phases.index(second),
            "Missing or misplaced capture and restore phase")


def emulator(folder, api, sha, previous, current, extra=()):
    path = folder / f"device-{api}"
    reference_display(path, api)
    data = read(path / "device.json")
    require(data["sha"] == sha and data["profile"] == api and data["upgradeFrom"] == previous and
            data["newVersion"] == current and int(data["oldVersion"]) < int(current),
            f"Wrong upgrade, profile or revision on API {api}")
    previous_gradle = git("show", previous + ":apps/mobile-viewer/app/build.gradle")
    require(re.search(r"\bversionCode\s+(\d+)", previous_gradle)[1] == data["oldVersion"],
            f"Wrong previous version on API {api}")
    require(set(data["checks"]) == set((*DEVICE, *(e["check"] for e in extra))) and all(v is True for v in data["checks"].values()),
            f"Device check missing on API {api}")
    stages = (*BASE_STAGES, *(e["stage"] for e in extra))
    for stage in stages:
        log = (path / f"{stage}.log").read_text()
        require(log.splitlines().count("OK (1 test)") == 1 and "FAILURES" not in log,
                f"Invalid instrumentation log {api} {stage}")
    require((path / "logcat.log").is_file() and not (path / "failed.png").exists(),
            f"Incomplete device diagnostics on API {api}")
    for name in ("live", "live-detail", "offline", "offline-detail", "local-trash-detail", "landscape"):
        pic = screenshot(path / f"{name}.png")
        expected = (2340, 1080) if name == "landscape" else (1080, 2340)
        require(pic.size == expected, f"Wrong dimensions {api} {name}")
        if name != "landscape":
            verify_media(pic, name.endswith("-detail"))
    if "localTrashConnected" in stages:
        pic = screenshot(path / "connected-restore.png")
        require(pic.height > pic.width, f"Wrong connected restore orientation API {api}")
        verify_media(pic, False)
    if "managementConnected" in stages:
        for name in ("exclusions", "storage"):
            pic = screenshot(path / f"{name}.png")
            require(pic.height > pic.width, f"Wrong management orientation API {api} {name}")
    if "multiLibraryConnected" in stages:
        for name in ("libraries-live", "library-navigation"):
            pic = screenshot(path / f"{name}.png")
            require(pic.height > pic.width, f"Wrong library screen orientation API {api} {name}")
    if "multiLibraryOffline" in stages:
        pic = screenshot(path / "libraries-offline.png")
        require(pic.height > pic.width, f"Wrong offline library manager orientation API {api}")
        pic = screenshot(path / "library-secondary.png")
        require(pic.height > pic.width, f"Wrong secondary gallery orientation API {api}")
        verify_media(pic, False)
    if "importConnected" in stages:
        for name in ("import-review", "import-confirm", "import-queue", "sync-toolbar", "sync-options"):
            pic = screenshot(path / f"{name}.png")
            require(pic.height > pic.width, f"Wrong import screen orientation API {api} {name}")
            if name == "sync-toolbar":
                verify_media(pic, False)
    if "importOffline" in stages:
        for name in ("import-offline", "sync-offline"):
            pic = screenshot(path / f"{name}.png")
            require(pic.height > pic.width, f"Wrong offline import orientation API {api} {name}")
    if "insightsConnected" in stages:
        for name in ("insights-live", "insights-history", "insights-storage", "insights-untagged",
                     "insights-offline", "insights-stills"):
            pic = screenshot(path / f"{name}.png")
            require(pic.height > pic.width, f"Wrong insights orientation API {api} {name}")
    if "inspectorConnected" in stages:
        for name in ("inspector-live", "inspector-import", "inspector-offline"):
            pic = screenshot(path / f"{name}.png")
            require(pic.height > pic.width, f"Wrong inspector orientation API {api} {name}")
    log = (path / "logcat.log").read_text()
    if int(current) >= 901:
        prior_beta = ("v0.9.0", "900")
        if int(current) >= 905:
            prior_beta = ("v0.9.4", "904")
        if int(current) >= 906:
            prior_beta = ("v0.10.3", "905")
        if int(current) >= 907:
            prior_beta = ("v0.10.4", "906")
        if int(current) >= 908:
            prior_beta = ("v0.10.5", "907")
        if int(current) >= 924:
            prior_beta = ("v0.10.21", "923")
        if int(current) >= 928:
            prior_beta = ("v0.10.25", "927")
        if int(current) >= 932:
            prior_beta = ("v0.10.29", "931")
        if int(current) >= 933:
            prior_beta = ("v0.10.30", "932")
        if int(current) >= 934:
            prior_beta = ("v0.10.31", "933")
        if int(current) >= 936:
            prior_beta = ("v0.10.33", "935")
        if int(current)>=953:
            if int(current)>=954:
                require_capture_phase(extra)
                require(screenshot(path / "feed-fixed.png").size==(1080,2340),"Missing saved feed resume")
            for view in ("video-quality", "video-split"):
                require(screenshot(path / (view+".png")).size==(1080,2340),"Missing split review "+view)
            require((path/"stream.log").read_text().strip()=="HTTPS: master, two playlists, two initializations, four segments", "Incomplete split HTTPS transfer")
            timing=(path/"split-timing.txt").read_text().splitlines()
            require(len(timing)==2,"Expected two track receipts")
            aac={93:"26445edc5cb13b0c600bb0f8e76da1e3f1e56bbaa2ca61ea9df89b28713648ab"}
            for row,(mime,expected,step) in zip(timing,[("video/avc",{24:"-"},83333),("audio/mp4a-latm",aac,21333)]):
                media,packets,start,end,payload=row.split()
                require(media==mime and expected.get(int(packets))==payload and 0<=int(start)<=30000 and abs(int(end)+step-2000000)<=50000,"Split content or timing mismatch")
        if int(current)>=952:
            for view in ("mp4-audio","mp4-silent","editor-frames","editor-trim","video-download","feed-options"):
                require(screenshot(path / (view+".png")).size==(1080,2340),"Missing MP4 review "+view)
        if int(current)>=951:
            require(screenshot(path / "rich-import.png").size==(1080,2340),"Missing mixed rich input review")
        if int(current)>=950:
            require(screenshot(path / "feed-selected.png").size==(1080,2340),"Missing selected feed")
        if int(current)>=949:
            require(screenshot(path / "music-linked.png").size==(1080,2340),"Missing repaired playlist playback")
        if int(current)>=948:
            require(screenshot(path / "profile-resume.png").size==(1080,2340),"Missing saved feed resume")
        if int(current)>=947:
            require(screenshot(path / "note-review.png").size==(1080,2340),"Missing batch note review")
        if int(current)>=946:
            require(screenshot(path / "rolling-search.png").size==(1080,2340),"Missing rolling rule review")
        controls = path
        if int(current) >= 955:
            controls = folder / "android-verification/test-lab-results/device"
            reference_display(controls, api)
            check_control_identity(controls, sha)
            require(not (controls / "failed.png").exists(), "Failed isolated control")
        if current in ("944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            capture_controls(controls, direct=current in ("945","946","947","948","949", "950", "951", "952", "953", "954", "955", "956"))
        if int(current)>=956:
            require((controls / "DownloadInputTest.log").read_text().splitlines().count("OK (1 test)")==1,
                    "Missing touch keyboard and DASH paste regression")
        if int(current)>=955:
            for picture in ("people-merge","eagle-labels"):
                require(screenshot(path / (picture+".png")).size==(1080,2340),"Missing label evidence")
            usb=(controls / "usb-vision.log").read_text().splitlines()
            require(usb.count("Connection check loaded only the selected model. Zero images and zero prompts.")==1 and
                    usb.count("Matched all six reviewed JPEGs in order at the HTTP test double. No model inference.")==1,
                    "Unverified model check or debug frame transfer")
            require((controls / "vision-stages.log").read_text().splitlines()==
                    "selection paired received included included included summary committed undo".split(),
                    "Incomplete synthetic Auto Tagger review")
            require((controls / "DeviceLabTest#usbVisionOffline.log").read_text().splitlines().count("OK (1 test)")==1,
                    "USB control failed")
            for picture in ("ai-availability", "vision-selection", "vision-applied"):
                require(screenshot(controls / (picture+".png")).size==(1080,2340),"Missing local AI evidence")
        if int(current)>=944:
            require(screenshot(path / "people-batch-landscape.png").size==(2340,1080),"Missing landscape batch review")
        if int(current)>=943:
            require(screenshot(path / "people-batch.png").size==(1080,2340),"Missing batch label review")
        if int(current)>=942:
            require(screenshot(path / "crop-position.png").size==(1080,2340),"Missing crop review")
        if int(current)>=941:
            for stage in ("gif-ready","gif-saved"):
                require(screenshot(path / f"{stage}.png").size==(1080,2340),f"Missing {stage} evidence")
        if int(current)>=939:
            if int(current) >= 952:
                import predecessor
                scope = plan()
                predecessor.audit(scope, int(current), read(path / "predecessor.json"))
                prior_beta = (scope["from"], str(scope["fromCode"]))
            else:
                prior_beta = recent_beta(int(current))
            require(screenshot(path / "jpeg-review.png").size==(1080,2340),"Missing JPEG review")
        require((previous, data["oldVersion"]) == prior_beta,
                f"Expected previous Beta upgrade on API {api}")
        if current == "901":
            require("importConnected" in stages and "importOffline" in stages,
                    f"Missing import scenarios on API {api}")
        if current == "902":
            require("inspectorConnected" in stages and "inspectorOffline" in stages,
                    f"Missing inspector scenarios on API {api}")
        if current in ("904", "905", "906", "907", "908", "909", "910", "911", "912", "913", "914", "915", "916", "917", "918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            feed_evidence(path, api, stages)
            if current in ("908", "909", "910", "911", "912", "913", "914", "915", "916", "917", "918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
                for name in ("compare-live", "compare-offline"):
                    require(screenshot(path / f"{name}.png").size == (1080, 2340), "Invalid wall capture")
        if current in ("905", "906", "907", "908", "909", "910", "911", "912", "913", "914", "915", "916", "917", "918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            for stage, label in (("standaloneOffline", "standalone-gallery"), ("videoToolsOffline", "video-tools")):
                require(stage in stages, f"Missing {stage} on API {api}")
                pic = screenshot(path / f"{label}.png")
                require(pic.height > pic.width, f"Wrong {label} orientation on API {api}")
        if current in ("909", "910", "911", "912", "913", "914", "915", "916", "917", "918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require("localAiConnected" in stages, "Missing local AI device check")
            require(screenshot(path / "local-ai.png").size == (1080, 2340), "Invalid local AI review capture")
        if current in ("913","914", "915", "916", "917", "918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            for name in ("fine-timing", "loop-options"):
                require(screenshot(path / f"{name}.png").size == (1080, 2340), "Invalid editor capture")
        if current in ("914","915", "916", "917", "918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "long-window.png").size == (1080, 2340), "Invalid long video capture")
        if current in ("915","916", "917", "918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            for name in ("library-picker", "touch-response"):
                require(screenshot(path / f"{name}.png").size == (1080, 2340), "Missing navigation evidence")
        if current in ("916","917", "918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "batch-undo.png").size == (1080, 2340), "Missing undo confirmation")
        if current in ("917","918", "919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "search-frame.png").size == (1080, 2340), "Missing GIF search selection")
        if current in ("918","919", "920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "music-repair.png").size == (1080, 2340), "Missing playlist recovery")
        if current in ("919","920", "921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "capture-retry.png").size == (1080, 2340), "Missing capture retry")
        if current in ("920","921", "922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "rename-review.png").size == (1080, 2340), "Missing rename review")
        if current in ("921","922", "923", "924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "shortlist.png").size == (1080, 2340), "Missing shortlist")
        if current in ("923","924", "925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            for view in ("live","offline"):
                require(screenshot(path / f"coverage-{view}.png").size == (1080, 2340), "Missing coverage view")
        if current in ("925","926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "capture-choices.png").size == (1080, 2340), "Missing video link review")
        if current in ("924","925", "926", "927", "928", "929", "930", "931", "932", "933", "934", "935", "936", "937", "938", "939", "940", "941", "942", "943", "944", "945", "946", "947", "948", "949", "950", "951", "952", "953", "954", "955", "956"):
            require(screenshot(path / "reference-match.png").size == (1080, 2340), "Missing reference search")
        if int(current) >= 927:
            require(screenshot(path / "reviewed-images.png").size == (1080, 2340), "Missing reviewed suggestions")
        if int(current) >= 932:
            require(screenshot(path / "people.png").size == (1080, 2340), "Missing offline label review")
        if int(current) >= 936:
            for name in ("labels-combine","paired-runner","saved-combination"):
                require(screenshot(path / (name+".png")).size == (1080, 2340), "Missing "+name)
            require((path/"bridge.log").read_text().splitlines()==[
                "rejected unexpected server certificate", "rejected invalid invitation", "cancelled before sample",
                "verified 8 bytes via TLS 1.3 and isolated worker",
                "rejected replacement peer before reconnect",
                "verified 8 bytes via TLS 1.3 and isolated worker",
                "verified 8 bytes via TLS 1.3 and isolated worker"],"Incomplete Android bridge evidence")
        if int(current) >= 934:
            for name in ("pc-ai-access","sample-review","find-settings") + (("quiet-playback",) if int(current)>=935 else ()):
                require(screenshot(path / (name+".png")).size == (1080, 2340), "Missing AI review screen")
        if int(current) >= 933:
            for label in ("labels-export", "labels-restore"):
                require(screenshot(path / (label+".png")).size == (1080, 2340), "Missing label backup review")
        if current == "903":
            require("insightsConnected" in stages and "insightsOffline" in stages,
                    f"Missing insights scenarios on API {api}")
        lanes = [("stable", "v0.8.11", "811", "directStableUpgrade")]
        if int(current) >= 902:
            origin = plan()["developmentFrom"]
            require(re.fullmatch(r"[a-f0-9]{40}", origin) and git("merge-base", origin, sha).strip() == origin,
                    f"Invalid development ancestor API {api}")
            gradle = git("show", origin + ":apps/mobile-viewer/app/build.gradle")
            code = re.search(r"\bversionCode\s+(\d+)", gradle)[1]
            require(int(code) + 1 == int(current), f"Invalid development predecessor API {api}")
            lanes.append(("development", origin, code, "directDevelopmentUpgrade"))
        previous_logs = []
        for lane, source, code, test in lanes:
            direct = read(path / f"{lane}-upgrade.json")
            require(direct == dict(sha=sha, profile=api, upgradeFrom=source, oldVersion=code,
                                   newVersion=current), f"Invalid direct {lane} upgrade on API {api}")
            for name in (f"{lane}-seed", test):
                evidence = (path / f"{name}.log").read_text()
                require(evidence.splitlines().count("OK (1 test)") == 1 and "FAILURES" not in evidence,
                        f"Invalid {lane} migration log {api} {name}")
            trace = (path / f"{lane}-logcat.log").read_text()
            expected = ("seedPrevious", test)
            for marker, prefix, earlier in reversed(previous_logs):
                if marker in trace:
                    require(trace.startswith(prefix), f"Mixed {lane} log on API {api}")
                    expected = (*earlier, *expected)
                    break
            require(not check_logcat(trace, api, expected), f"Unexpected {lane} migration warning API {api}")
            previous_logs.append((test, trace, expected))
        # An emulator may reuse an application UID after uninstall. Audit the
        # complete earlier prefix and its stage count in that case as well.
        for marker, prefix, earlier in reversed(previous_logs):
            if marker in log:
                require(log.startswith(prefix) and log.count("finished: seedPrevious(") == earlier.count("seedPrevious") + 1,
                        f"Mixed or incomplete upgrade log API {api}")
                stages = (*earlier, *stages)
                break
    return check_logcat(log, api, stages)


def check_scope(scope, report, groups):
    names = set()
    for feature in scope["features"]:
        name, tests = feature["name"], feature["tests"]
        require(name.strip() and name not in names, "Incomplete or duplicate feature description")
        device = feature["device"]
        require((isinstance(device, str) and device.strip()) or
                (device is None and feature.get("automatedOnlyReason", "").strip()),
                f"Specify the remaining device check or why automation suffices for {name}")
        names.add(name)
        require(tests and len(set(tests)) == len(tests) and all(
            group.split(":")[0] in {"node", "java", "browser", "visual", "device", "performance", "apk"}
            and group in groups for group in tests), f"Invalid coverage for {name}")
    require(report["features"] == [dict(feature, missing=[]) for feature in scope["features"]],
            "Release plan and checklist disagree")


def review(folder, out, sha, jobs):
    errors, facts = [], {}

    def inspect(name, fn):
        try:
            return fn()
        except (ValueError, KeyError, TypeError, IndexError, OSError, AttributeError, ET.ParseError,
                subprocess.CalledProcessError, AssertionError) as err:
            errors.append(name + " · " + line(err)[:300])

    def revision():
        require(re.fullmatch("[0-9a-f]{40}", sha) and git("rev-parse", "HEAD") == sha, "Wrong checkout")
        require(set(jobs) == set(JOBS) and all(jobs[j] == "success" for j in JOBS),
                "Jobs not successful: " + ", ".join(j for j in JOBS if jobs.get(j) != "success"))

    inspect("Run", revision)
    scope = inspect("Version plan", plan)
    report = inspect("Checklist", lambda: read(out / "report.json"))
    version = read(PLUGIN / "manifest.json")["version"]
    nodes = inspect("Node", lambda: node_results(folder))
    lab = inspect("Lab", lambda: lab_results(folder))
    suites = inspect("Java", lambda: host_results(folder))
    inspect("Artifacts", lambda: audit_packages.audit(folder, sha, version))
    visuals = inspect("Playwright", lambda: audit_browser(folder / "browser", sha, BROWSER))
    warnings = inspect("Performance", lambda: audit_performance.audit(folder / "performance", sha))
    device_warnings = []
    if scope:
        gradle = (ROOT / "apps/mobile-viewer/app/build.gradle").read_text()
        code = re.search(r"\bversionCode\s+(\d+)", gradle)[1]
        for api in PROFILES:
            device_warnings.extend(inspect("Android " + api, lambda: emulator(folder, api, sha, scope["from"], code, extra_stages(scope))) or [])

    def checklist():
        require((out / "changed-files.txt").read_text().strip() == git("diff", "--name-status", scope["from"], "HEAD"),
                "Incomplete list of changed files")
        require(report["schema"] == 1 and report["sha"] == sha and report["version"] == version
                and report["physicalAcceptance"] == "pending", "Wrong checklist identity or physical acceptance")
        require((out / "full-checklist.md").read_text() == render(report), "Markdown differs from JSON")
        require(report["warnings"] == warnings, "Missing performance findings")
        rows = report["rows"]
        require(rows and all(r["passed"] is True and r["title"] and r["evidence"] for r in rows),
                "Open or empty automated checks")
        groups = [f"job:{j}" for j in JOBS] + [group for group, _ in nodes]
        groups += ["lab:" + name for name in lab]
        groups += ["core:assets", "core:versions", "core:plugin-sha256",
                   "apk:app-debug.apk", "apk:app-release-unsigned.apk"]
        groups += ["java:" + s for s in suites] + ["browser:" + k for k in BROWSER]
        groups += ["visual:" + k for k in visuals] + ["performance:" + k for k in METRICS]
        groups += ["device:" + k for api in PROFILES for k in device_checks(scope)]
        check_scope(scope, report, groups)
        groups += ["feature"] * len(scope["features"])
        require(Counter(groups) == Counter(r["group"] for r in rows), "Missing or duplicate checklist rows")
        titles = Counter(nodes + [("device:" + k, f"API {api} · {k}") for api in PROFILES for k in device_checks(scope)])
        require(titles == Counter((r["group"], r["title"]) for r in rows
                                  if r["group"].startswith(("node:", "device:"))), "Test names disagree")
        metrics = read(folder / "performance/performance.json")["metrics"]
        details = [(f"performance:{k}", f"{m['label']} · {m['candidate']['median']} {m['unit']}")
                   for k, m in metrics.items()]
        details += [("visual:" + k, f"{k.replace('/', ' ')} · {n} pixels changed") for k, n in visuals.items()]
        details += [("feature", f["name"]) for f in scope["features"]]
        require(Counter(details) == Counter((r["group"], r["title"]) for r in rows
                if r["group"].startswith(("visual:", "performance:", "feature"))), "Review values disagree")
        # Also ensure no text, links or evidence references changed between passes.
        require(collect(folder, sha, jobs) == report, "Checklist drift between passes")
        facts.update(rows=len(rows), node=len(nodes), java=len(suites), lab=len(lab), visualPixels=visuals,
                     browser=len(BROWSER), androidAPIs=PROFILES, features=len(scope["features"]))

    if not errors:
        inspect("Cross-check", checklist)
    return dict(schema=1, sha=sha, version=version, status="blocked" if errors else "passed", errors=errors,
                facts=facts, warnings=(warnings or []) + device_warnings,
                physicalAcceptance="pending", signedAssets="separate"), scope


def acceptance(result, scope):
    lines = [f"# WingShelf {result['version']} · {result['status'].upper()}", "", f"Commit `{result['sha']}`", ""]
    if result["errors"]:
        lines += ["## Blocked · resolve before handover", ""]
        lines += ["- [ ] " + err for err in result["errors"]]
        lines += ["", "Use full-checklist.md and the job artifacts to diagnose missing or failed evidence."]
    else:
        f = result["facts"]
        lines += ["## Automated checks passed", "",
                  f"{f['rows']} checklist entries including {f['node']} Node tests, {f['lab']} lab checks, {f['java']} JVM suites, "
                  f"{f['browser']} browser flows, {len(f['visualPixels'])} visual comparisons and "
                  f"upgrades on Android API {', '.join(PROFILES)}. See full-checklist.md for each result."]
    lines += ["", "## Open engineering review", "",
              "- [ ] Review the approved feature list, changed files, screenshots and any performance findings.",
              "- [ ] Separately verify the final signed assets and confirm channel authorization under the maintainer policy."]
    lines += ["- [ ] " + line(w) for w in result["warnings"]]
    lines += ["", "## Physical acceptance pending", ""]
    if scope and not result["errors"]:
        checks = dict.fromkeys(line(x["device"]) for x in scope["features"] if x["device"])
        lines += ["- [ ] " + check for check in checks] or ["No additional feature-specific device checks."]
    else:
        lines += ["Device handover is blocked. Correct the evidence and rerun the complete workflow."]
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    parser.add_argument("out", type=Path)
    args = parser.parse_args()
    args.out.mkdir(exist_ok=True, parents=True)
    result, scope = review(args.folder, args.out, os.environ["GITHUB_SHA"], json.loads(os.environ["LAB_JOBS"]))
    (args.out / "audit.json").write_text(json.dumps(result, indent=2) + "\n")
    summary = acceptance(result, scope)
    (args.out / "acceptance.md").write_text(summary)
    print(summary)
    if os.getenv("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as out:
            out.write(summary)
            if result["status"] == "passed":
                checklist = (args.out / "full-checklist.md").read_text()
                if len(checklist.encode()) < 800_000:
                    out.write("\n<details><summary>Full audited checklist</summary>\n\n")
                    out.write(checklist)
                    out.write("\n</details>\n")
    raise SystemExit(int(result["status"] != "passed"))
