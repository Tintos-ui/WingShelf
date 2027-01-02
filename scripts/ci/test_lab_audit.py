"""Negative controls for false-green evidence and acceptance reports."""
import json
from pathlib import Path
import tempfile
import unittest
import zipfile
from unittest.mock import patch

from PIL import Image

import audit_packages
import audit_performance
import lab_audit as audit
from lab_report import collect, render, extra_stages, check_perspectives, PERSPECTIVES


class AuditTests(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.sha = "a" * 40
        self.jobs = dict.fromkeys(audit.JOBS, "success")

    def test_isolated_controls_require_same_revision_and_continuous_process(self):
        proof = self.root / "controls.sha"
        browser = self.root / "firefox-control.log"
        cold = "Firefox image share PID cold cold 3321"
        warm = "Firefox image share PID warm 3321 3321"
        for sha, lines in [("b"*40, [cold, warm]), (self.sha, [warm]),
                           (self.sha, [cold, warm.replace("3321", "7744")]),
                           (self.sha, [cold, warm[:-1]+"2"]), (self.sha, [cold, warm, warm])]:
            proof.write_text(sha+"\n")
            browser.write_text("\n".join(lines))
            with self.assertRaises(ValueError):
                audit.check_control_identity(self.root, self.sha)
        browser.write_text(cold+"\n"+warm)
        audit.check_control_identity(self.root, self.sha)

    def test_capture_requires_imported_bytes_and_browser_handoff(self):
        for control in ("VideoTransferTest", "VideoFilesTest"):
            (self.root / (control + ".log")).write_text("OK (1 test)\n")
        video = self.root / "video-control.log"
        movie = "Reviewed and saved one MP4 53848 SHA256 918d62d6574a5fc8ae20ab733f27324e8031b325ae66f754702b278add8155b4"
        video.write_text(movie)
        with self.assertRaisesRegex(ValueError, "imported-byte"):
            audit.capture_controls(self.root)
        video.write_text(movie + "\nFiles picker verified 13379 bytes")
        firefox = self.root / "firefox-control.log"
        modes = [f"Firefox native share reviewed and byte verified {mode}\n"
                 f"{mode} all three staged, order verified, no downloads" for mode in ("cold", "warm")]
        firefox.write_text(modes[0])
        with self.assertRaisesRegex(ValueError, "warm"):
            audit.capture_controls(self.root)
        firefox.write_text("\n".join(modes + ["Web Share text retained all three URLs"]))
        audit.capture_controls(self.root)
        proof = ["Firefox: pinned video URL staged",
                 "Firefox: video downloaded, no item committed before review",
                 "Firefox: reviewed HTTPS video committed once 13379 3d3e714d6697c291d39d3da11a142d4a95b4fcda231758e79cc7edb4a9b5688d"]
        base = firefox.read_text() + "\n"
        for bad in ([], proof[:2], proof[::-1], proof + proof, proof[:2]+[proof[-1][:-1]+"0"]):
            firefox.write_text(base + "\n".join(bad))
            with self.assertRaisesRegex(ValueError, "HTTPS video"):
                audit.capture_controls(self.root, direct=True)
        firefox.write_text(base + "\n".join(proof))
        audit.capture_controls(self.root, direct=True)
        (self.root / "VideoFilesTest.log").write_text("FAILURES!!!\nOK (1 test)\n")
        with self.assertRaisesRegex(ValueError, "VideoFilesTest"):
            audit.capture_controls(self.root)

    def test_release_specific_scenarios_are_opt_in(self):
        scope={"deviceStages":[{"stage":"newFlow", "check":"new-flow", "phase":"connected"}]}
        self.assertEqual(extra_stages(scope)[0]["check"], "new-flow")
        self.assertEqual(extra_stages({}), [])
        scope["deviceStages"].append(dict(scope["deviceStages"][0]))
        with self.assertRaisesRegex(ValueError, "duplicate"):
            extra_stages(scope)

    def test_feature_matrix_must_cover_all_perspectives(self):
        feature={"name":"New feature", "tests":["node:example.test.mjs"], "device":None, "coverage":{}}
        scope={"version":"0.8.11", "features":[feature]}
        with self.assertRaisesRegex(ValueError,"perspectives"):
            check_perspectives(scope)
        feature["coverage"]={key:[{"scenario":"Run the action", "expected":"Observe the result", "evidence":"node:example.test.mjs"}] for key in PERSPECTIVES}
        check_perspectives(scope)
        feature["coverage"]["safety"][0]["evidence"]="unmapped"
        with self.assertRaisesRegex(ValueError,"mapped test"):
            check_perspectives(scope)

    def test_incomplete_run(self):
        report = collect(self.root, self.sha, self.jobs)
        self.assertIn("Performance evidence unavailable", render(report))
        self.assertTrue(all(x["missing"] for x in report["features"]))
        with patch.object(audit, "git", return_value=self.sha):
            result, scope = audit.review(self.root, self.root, self.sha, self.jobs)
        self.assertEqual(result["status"], "blocked")
        self.assertNotIn("Automated checks passed", audit.acceptance(result, scope))

    def test_skipped_job(self):
        with patch.object(audit, "git", return_value=self.sha):
            result, _ = audit.review(self.root, self.root, self.sha, dict(self.jobs, device="skipped"))
        self.assertIn("device", result["errors"][0])

    def test_stale_revision(self):
        with patch.object(audit, "git", return_value="b" * 40):
            result, _ = audit.review(self.root, self.root, self.sha, self.jobs)
        self.assertIn("Wrong checkout", result["errors"][0])

    def test_skipped_case(self):
        core = self.root / "core-verification/test-lab-results"
        core.mkdir(parents=True)
        (core / "node.xml").write_text('<testsuites><testcase name="sync" '
            'file="/repo/plugins/mobile-connect/viewer/test/sync.test.mjs"><skipped/></testcase></testsuites>')
        with self.assertRaisesRegex(ValueError, "skipped"):
            audit.node_results(self.root)

    def test_unknown_feature_evidence(self):
        f = dict(name="Media", tests=["browser:unknown"], device="Verify playback")
        with self.assertRaisesRegex(ValueError, "coverage"):
            audit.check_scope({"features": [f]}, {"features": [dict(f, missing=[])]}, ["browser:media"])

    def test_no_redundant_device_check(self):
        f = dict(name="Parser", tests=["node:example.test.mjs"], device=None)
        scope = {"features": [f]}
        with self.assertRaisesRegex(ValueError, "remaining device check"):
            audit.check_scope(scope, {}, f["tests"])
        f["automatedOnlyReason"] = "Pure parser with explicit input and output examples."
        audit.check_scope(scope, {"features": [dict(f, missing=[])]}, f["tests"])

    def device_fixture(self):
        device = self.root / "device-37"
        device.mkdir()
        (device / "display.log").write_text("API: 37\nRelease: 17\nABI: x86_64\n"
                                           "Physical size: 1080x2340\nPhysical density: 420\n")
        (device / "emulator-version.log").write_text("Pkg.Revision = 37.3.10\n")
        return device

    def test_reference_display_rejects_mismatched_runtime(self):
        self.assertEqual(audit.PROFILES, ("37",))
        device = self.device_fixture()
        audit.reference_display(device, "37")
        log = device / "display.log"
        actual = log.read_text()
        for change in (actual.replace("2340", "2400"), actual.replace("420", "440"),
                       actual.replace("API: 37", "API: 36"), actual + "Override size: 360x640\n"):
            log.write_text(change)
            with self.assertRaisesRegex(ValueError, "Galaxy A56"):
                audit.reference_display(device, "37")
        log.write_text(actual)
        (device / "emulator-version.log").unlink()
        with self.assertRaises(FileNotFoundError):
            audit.reference_display(device, "37")

    def test_bad_upgrade(self):
        device = self.device_fixture()
        (device / "device.json").write_text(json.dumps(dict(profile="37", sha=self.sha,
            upgradeFrom="v0.8.8", newVersion="809", oldVersion="809")))
        with self.assertRaisesRegex(ValueError, "upgrade"):
            audit.emulator(self.root, "37", self.sha, "v0.8.8", "809")

    def test_import_upgrade_evidence(self):
        device = self.device_fixture()
        extra = (dict(stage="importConnected", check="import-connected"),
                 dict(stage="importOffline", check="import-offline"))
        checks = dict.fromkeys((*audit.DEVICE, "import-connected", "import-offline"), True)
        (device / "device.json").write_text(json.dumps(dict(profile="37", sha=self.sha, checks=checks,
            upgradeFrom="v0.9.0", newVersion="901", oldVersion="900")))
        (device / "stable-upgrade.json").write_text(json.dumps(dict(profile="37", sha=self.sha,
            upgradeFrom="v0.8.11", newVersion="901", oldVersion="811")))
        stages = (*audit.BASE_STAGES, "importConnected", "importOffline")
        for stage in (*stages, "stable-seed", "directStableUpgrade"):
            (device / f"{stage}.log").write_text("OK (1 test)\n")

        def log(*names):
            return "".join(f"finished: {name}(de.eaglemobile.viewer.DeviceLabTest)\n"
                           "run finished: 1 tests, 0 failed, 0 ignored\n" for name in names)

        def check():
            return audit.emulator(self.root, "37", self.sha, "v0.9.0", "901", extra)

        def shot(path):
            return Image.new("RGB", (2340, 1080) if path.name == "landscape.png" else (1080, 2340))

        stable = log("seedPrevious", "directStableUpgrade")
        (device / "stable-logcat.log").write_text(stable)
        with patch.object(audit, "git", return_value="versionCode 900"), \
                patch.object(audit, "screenshot", side_effect=shot) as captures, \
                patch.object(audit, "verify_media"):
            for prefix in ("", stable):
                (device / "logcat.log").write_text(prefix + log(*stages))
                self.assertEqual(check(), [])
            self.assertTrue({"import-review.png", "import-confirm.png", "import-queue.png",
                             "import-offline.png", "sync-toolbar.png", "sync-options.png",
                             "sync-offline.png"}.issubset({c.args[0].name for c in captures.call_args_list}))
            for name in ("sync-toolbar.png", "sync-options.png", "sync-offline.png"):
                with self.subTest(screenshot=name):
                    captures.side_effect = lambda path: Image.new("RGB", (844, 390)) if path.name == name else shot(path)
                    with self.assertRaisesRegex(ValueError, "orientation API 37 " + name[:-4]):
                        check()
            captures.side_effect = shot
            (device / "stable-logcat.log").write_text(stable + "FATAL EXCEPTION: main")
            with self.assertRaisesRegex(ValueError, "Android app error"):
                check()
            (device / "stable-logcat.log").write_text(log("seedPrevious"))
            with self.assertRaisesRegex(ValueError, "Missing instrumentation"):
                check()
            (device / "stable-upgrade.json").unlink()
            with self.assertRaises(FileNotFoundError):
                check()

    def test_049_public_upgrade_after_tag_repair(self):
        plan = json.loads((audit.ROOT / "test-lab/versions/0.10.49.json").read_text())
        self.assertEqual(plan["from"], "v0.10.41")
        self.assertEqual(audit.recent_beta(941), ("v0.10.35", "937"))
        self.assertEqual(audit.recent_beta(942), ("v0.10.38", "940"))
        self.assertEqual(audit.recent_beta(950), ("v0.10.38", "940"))
        self.assertEqual(audit.recent_beta(951), (plan["from"], "943"))

    def test_development_upgrade_evidence(self):
        device = self.device_fixture()
        extra = (dict(stage="inspectorConnected", check="inspector-connected"),
                 dict(stage="inspectorOffline", check="inspector-offline"))
        origin = "b" * 40
        checks = dict.fromkeys((*audit.DEVICE, *(e["check"] for e in extra)), True)
        def record(source, code):
            return dict(profile="37", sha=self.sha, upgradeFrom=source,
                        oldVersion=code, newVersion="902")
        (device / "device.json").write_text(json.dumps(dict(record("v0.9.0", "900"), checks=checks)))
        (device / "stable-upgrade.json").write_text(json.dumps(record("v0.8.11", "811")))
        predecessor = device / "development-upgrade.json"
        predecessor.write_text(json.dumps(record(origin, "901")))
        stages = (*audit.BASE_STAGES, "inspectorConnected", "inspectorOffline")
        for stage in (*stages, "stable-seed", "development-seed", "directStableUpgrade", "directDevelopmentUpgrade"):
            (device / f"{stage}.log").write_text("OK (1 test)\n")

        def trace(*names):
            return "".join(f"finished: {name}(de.eaglemobile.viewer.DeviceLabTest)\n"
                           "run finished: 1 tests, 0 failed, 0 ignored\n" for name in names)
        def check():
            return audit.emulator(self.root, "37", self.sha, "v0.9.0", "902", extra)
        def git(command, path, *args):
            if command == "merge-base":
                return origin
            return "versionCode 901" if path.startswith(origin) else "versionCode 900"
        def shot(path):
            return Image.new("RGB", (2340, 1080) if path.name == "landscape.png" else (1080, 2340))
        stable = trace("seedPrevious", "directStableUpgrade")
        development = trace("seedPrevious", "directDevelopmentUpgrade")
        (device / "stable-logcat.log").write_text(stable)
        with patch.object(audit, "git", side_effect=git), patch.object(audit, "screenshot", side_effect=shot), \
                patch.object(audit, "plan", return_value={"developmentFrom":origin}), patch.object(audit, "verify_media"):
            for prefix in ("", stable):
                (device / "development-logcat.log").write_text(prefix + development)
                for earlier in ("", prefix + development):
                    (device / "logcat.log").write_text(earlier + trace(*stages))
                    self.assertEqual(check(), [])
            predecessor.write_text(json.dumps(record("f" * 40, "901")))
            with self.assertRaisesRegex(ValueError, "Invalid direct development"):
                check()
            predecessor.write_text(json.dumps(record(origin, "901")))
            (device / "development-seed.log").write_text("FAILURES\n")
            with self.assertRaisesRegex(ValueError, "Invalid development migration"):
                check()

    def test_feed_requires_both_stages_and_rendered_orientation(self):
        stages = ("feedConnected", "feedOffline")
        with self.assertRaisesRegex(ValueError, "Missing feed scenarios"):
            audit.feed_evidence(self.root, "37", stages[:1])
        def frame(path):
            wide = path.stem == "feed-landscape"
            image = Image.new("RGB", (844, 390) if wide else (390, 844))
            if path.stem == "feed-image":
                image.paste((88, 124, 146), (20, 200, 320, 600))
            if path.stem == "feed-offline":
                image.paste((214, 167, 123), (20, 200, 320, 600))
                image.paste((232, 206, 169), (200, 220, 260, 280))
            return image
        with patch.object(audit, "screenshot", side_effect=frame) as shots:
            audit.feed_evidence(self.root, "37", stages)
            self.assertEqual({call.args[0].stem for call in shots.call_args_list},
                             {"feed-image", "feed-gif", "feed-video", "feed-landscape", "feed-offline"})
        with patch.object(audit, "screenshot", return_value=Image.new("RGB", (390, 844))):
            with self.assertRaisesRegex(ValueError, "wrong media view"):
                audit.feed_evidence(self.root, "37", stages)
        def missing_coast(path):
            pic = frame(path)
            if path.stem == "feed-offline":
                pic.paste((6, 7, 10), (0, 200, pic.width, 600))
            return pic
        with patch.object(audit, "screenshot", side_effect=missing_coast):
            with self.assertRaisesRegex(ValueError, "Missing rendered Coast"):
                audit.feed_evidence(self.root, "37", stages)
        portrait = frame(self.root / "feed-image.png")
        with patch.object(audit, "screenshot", return_value=portrait):
            with self.assertRaisesRegex(ValueError, "Wrong feed orientation"):
                audit.feed_evidence(self.root, "37", stages)

    def test_blank_screenshot(self):
        shot = self.root / "offline.png"
        Image.new("RGB", (390, 844)).save(shot)
        with self.assertRaisesRegex(ValueError, "Blank"):
            audit.screenshot(shot)

    def test_incomplete_frame(self):
        frame = Image.new("RGB", (390, 844), (12, 14, 21))
        with self.assertRaisesRegex(ValueError, "loading screen"):
            audit.verify_media(frame, False)
        frame.paste((88, 124, 146), (20, 200, 190, 450))
        audit.verify_media(frame, True)
        frame.paste((214, 167, 123), (200, 200, 370, 450))
        audit.verify_media(frame, False)
        with self.assertRaisesRegex(ValueError, "wrong media view"):
            audit.verify_media(frame, True)

    def test_each_method_requires_its_own_runner_summary(self):
        stages = ("standaloneOffline", "captureRestoreOffline")
        def method(pid, stage):
            return (f"I/TestRunner({pid}): run started: 1 tests\n"
                    f"I/TestRunner({pid}): finished: {stage}(de.eaglemobile.viewer.DeviceLabTest)\n")
        def end(pid):
            return f"I/TestRunner({pid}): run finished: 1 tests, 0 failed, 0 ignored\n"
        a, b = method(15858, stages[0]), method(20861, stages[1])
        x, y = end(15858), end(20861)
        self.assertEqual(audit.check_logcat(a+x+b+y, "37", stages), [])
        for bad in [a+b+y, a+b+y+y, a+y+b+x, a+x+x+b, a+b+x+y]:
            with self.subTest(log=bad), self.assertRaises(ValueError):
                audit.check_logcat(bad, "37", stages)

    def test_cold_boot_anr_recovery(self):
        def log(stage, note):
            return (f"run started: 1 tests\nstarted: {stage}(de.eaglemobile.viewer.DeviceLabTest)\n"
                    f"{note}\nfinished: {stage}(de.eaglemobile.viewer.DeviceLabTest)\n"
                    "run finished: 1 tests, 0 failed, 0 ignored\n")

        launcher = "W/TestRunner( 123): Cold boot: dismissing Pixel Launcher ANR"
        setup = "W/TestRunner( 123): Cold boot: dismissing Google SDK Setup ANR"
        valid = log("upgradedLive", launcher + "\n" + setup)
        warnings = audit.check_logcat(valid, "37", ("upgradedLive",))
        self.assertEqual(len(warnings), 2)
        self.assertIn("system launcher", warnings[0])
        self.assertIn("Google SDK Setup", warnings[1])
        for note in ("ANR in de.eaglemobile.viewer", "ANR in another.process",
                     "WingShelf isn’t responding", "Other app isn't responding", "FATAL EXCEPTION: main"):
            with self.subTest(note=note), self.assertRaisesRegex(ValueError, "Android app error"):
                audit.check_logcat(valid + note, "37", ("upgradedLive",))
        for note in ("Cold boot: dismissing WingShelf ANR", "Cold boot: dismissing Other ANR",
                     setup + "\n" + setup, "Closing completed WingShelf scenario\n" + launcher):
            with self.subTest(note=note), self.assertRaisesRegex(ValueError, "Unexpected ANR dismissal"):
                audit.check_logcat(log("upgradedLive", note), "37", ("upgradedLive",))
        with self.assertRaisesRegex(ValueError, "Unexpected ANR dismissal"):
            audit.check_logcat(log("multiLibraryConnected", setup), "37", ("multiLibraryConnected",))

    def test_renderer_loss(self):
        log = "".join(f"run started: 1 tests\nfinished: {stage}(de.eaglemobile.viewer.DeviceLabTest)\n"
                      "run finished: 1 tests, 0 failed, 0 ignored\n"
                      for stage in ("seedPrevious", "upgradedLive", "disconnectedOffline", "localTrashOffline"))
        crash = "Renderer process (123) crash detected (code -1)."
        with self.assertRaisesRegex(ValueError, "failed during interaction"):
            audit.check_logcat(log + crash, "37")
        warnings = audit.check_logcat(log + "Closing completed WingShelf scenario\n" + crash, "37")
        self.assertIn("teardown", warnings[0])
        self.assertEqual(audit.check_logcat(log, "37"), [])

    def test_capture_requires_prior_offline_state(self):
        first = dict(stage="standaloneOffline", check="standalone-offline", phase="offline")
        second = dict(stage="captureRestoreOffline", check="capture-restore-offline", phase="offline")
        audit.require_capture_phase([first, second])
        for phases in ([first], [second], [second, first], [first, second, second],
                       [first, dict(second, phase="connected")], [first, dict(second, check="other")]):
            with self.assertRaisesRegex(ValueError, "capture and restore"):
                audit.require_capture_phase(phases)

    def test_standalone_renderer_lifetime(self):
        def review(events):
            start = "run started: 1 tests\nI/TestRunner( 123): started: standaloneOffline(de.eaglemobile.viewer.DeviceLabTest)\n"
            end = "\nfinished: standaloneOffline(de.eaglemobile.viewer.DeviceLabTest)\nrun finished: 1 tests, 0 failed, 0 ignored\n"
            return audit.check_logcat(start + "\n".join(events) + end, "37", ("standaloneOffline",))

        create = "I/WingShelfViewer( 123): Creating WebView"
        destroy = "I/WingShelfViewer( 123): WebView destroyed"
        exit_row = "E/chromium( 123): Renderer process (99) crash detected (code -1)."
        self.assertIn("explicit WebView destruction", review([create, destroy, exit_row, create])[0])
        for rows in ([create, exit_row], [destroy, exit_row], [create, destroy, create, exit_row],
                     [create, destroy, exit_row, exit_row], [create, destroy, exit_row.replace("123", "124")],
                     [create, destroy, exit_row.replace("-1", "5")]):
            with self.subTest(rows=rows), self.assertRaisesRegex(ValueError, "failed during interaction"):
                review(rows)

    def test_missing_measurements(self):
        (self.root / "performance.json").write_text(json.dumps(dict(schema=1, status="passed",
            sha=self.sha, baselineSha=audit_performance.BASELINE, workload=audit_performance.WORKLOAD,
            environment=dict(node="24", cpu="cpu", platform="linux", arch="x64"), metrics={})))
        with self.assertRaisesRegex(ValueError, "metric set"):
            audit_performance.audit(self.root, self.sha)

    def test_debug_transport_is_never_in_release(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/"sample.apk"
            for name,data in [("classes2.dex", b"Lde/eaglemobile/viewer/RunnerLink;"),
                              ("assets/tagger/index.html", b"text")]:
                with zipfile.ZipFile(path, "w") as z:
                    z.writestr(name,data)
                with self.assertRaises(ValueError):
                    audit_packages.reject_debug_ai(path)

    def test_media_diagnostics_fixtures(self):
        self.assertEqual(audit_packages.diagnostics("0.10.3"), {})
        files = audit_packages.diagnostics("0.10.4")
        self.assertEqual(audit_packages.diagnostics("0.10.5"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.6"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.7"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.8"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.9"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.10"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.11"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.12"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.13"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.14"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.15"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.16"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.17"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.18"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.19"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.20"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.21"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.22"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.23"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.24"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.25"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.26"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.27"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.28"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.29"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.30"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.31"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.32"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.33"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.37"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.38"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.40"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.41"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.42"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.43"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.44"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.45"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.46"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.47"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.48"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.49"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.50"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.51"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.52"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.53"), files)
        self.assertEqual(audit_packages.diagnostics("0.10.54"), files)
        self.assertEqual(len(files), 5)
        self.assertLess(sum(p.stat().st_size for p in files.values()), 120 * 1024)
        for file, markers in (("avc.mp4", (b"avc1", b"mp4a")), ("hevc.mp4", (b"hvc1", b"mp4a")),
                              ("vp9.webm", (b"V_VP9", b"A_OPUS")), ("av1.mkv", (b"V_AV1", b"A_OPUS"))):
            clip = files["assets/diagnostics/" + file].read_bytes()
            for marker in markers:
                self.assertIn(marker, clip)
        with Image.open(files["assets/diagnostics/pulse.gif"]) as gif:
            delays = []
            for frame in range(gif.n_frames):
                gif.seek(frame)
                delays.append(gif.info["duration"])
            self.assertEqual(delays, [80, 120] * 7 + [100])
        apk = self.root / "fixture.apk"
        for truncate in (False, True):
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("AndroidManifest.xml", b"manifest")
                archive.writestr("classes.dex", b"dex")
                for name, file in files.items():
                    data = file.read_bytes()
                    archive.writestr(name, data[:-1] if truncate and name.endswith(".gif") else data)
            if truncate:
                with self.assertRaisesRegex(ValueError, "differs at"):
                    audit_packages.verify_zip(apk, files, ("assets/viewer/", "assets/diagnostics/"))
            else:
                audit_packages.verify_zip(apk, files, ("assets/viewer/", "assets/diagnostics/"))

    def test_wrong_package_hash(self):
        core = self.root / "core-verification/test-lab-results"
        core.mkdir(parents=True)
        (core / "core.sha").write_text(self.sha)
        (core.parent / "test.eagleplugin").write_bytes(b"changed")
        (core / "hashes").write_text("0" * 64 + "  test.eagleplugin\n")
        with self.assertRaisesRegex(ValueError, "hashes"):
            audit_packages.verify_files(self.root, "core", self.sha, "hashes", ["test.eagleplugin"])
