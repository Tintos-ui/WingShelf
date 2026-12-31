# Quality review for the Beta channel

## Advisory analysis

[Advisory quality](../.github/workflows/quality.yml) is separate from the [Test Lab](TEST_LAB.md). On relevant Beta pull requests and pushes it runs full Android lint and CodeQL for Java, JavaScript and Actions. Java uses source analysis without a build, so generated classes and unresolved dependencies may limit coverage. Only the CodeQL job can write security events. Keep sensitive findings in GitHub security reporting. No signing, publishing, paid AI scans or model keys belong here.

From `apps/mobile-viewer`, run `bash gradlew --no-daemon :app:lintRelease`. Inspect `app/build/reports/lint-results-release.html` even when Gradle exits nonzero. Run `python3 ../../scripts/quality/lint_summary.py app/build/reports/lint-results-release.xml` to compare counts. Missing reports are a workflow error. The [snapshot](../scripts/quality/lint-counts.json) records counts by rule and severity without suppressing findings. Review the individual locations before changing it in a dedicated diff. Counts alone cannot show whether one issue replaced another.

Baseline at [8d598f6](https://github.com/Tintos-ui/WingShelf/commit/8d598f6e10c28561b8c875cdf5d5579287087080), JDK 17, Gradle 8.9 and SDK 35: 49 errors and 96 warnings. Offline runs can omit the four dependency freshness warnings.

Local recheck against build 910 removed 47 unstable API errors with five scoped opt-ins. Offline release lint retained the same 70 warnings. The original historical snapshot stays intact. The ten affected release classes including nested types had identical executable instructions in the Java disassembly. Device playback still requires its normal regression run.

1. Keep the API 28 reachability fence guarded for the API 26 minimum. The receive-content listener supplies a grant only on API 31 and later. Keep light navigation bar styling in the API 27 resource variant. The Android 17 reference profile cannot verify behavior on Android 8.
2. Media3 1.8.0 opt-ins cover the authenticated range data source, renderer creation, progressive media source, frame counters and diagnostic listener. Check these contracts before every Media3 upgrade. Retest authenticated seeking, cancellation, decoder fallback, rendered frames and diagnostics. Never silence the unstable API rule globally. Assess WebView JavaScript, backup rules, available storage and touch accessibility warnings in context.
3. Triage the 75 text internationalization warnings and remaining platform, resource and dependency notices. Lint findings are leads for review, not confirmed user failures.

[Dependabot configuration](https://github.com/Tintos-ui/WingShelf/blob/main/.github/dependabot.yml) lives on the default branch and targets `release/beta` for monthly grouped Gradle and Actions proposals, at most one open version PR per ecosystem. Check wrapper and action pins against official sources, review compatibility and test before merging. Major upgrades need separate planning. Version proposals do not enable security updates or auto-merge. The active npm manifests have no dependency entries. Reconsider npm when an installable dependency appears.

## Independent Codex review before Beta

Use a fresh Codex reviewer independent of the implementer. Supply the previous public Beta tag, exact candidate SHA, version plan, diff, Test Lab run and screenshots. Ask for findings before sharing the implementer's conclusions. Reuse the existing checklist and audit. No extra CI approval job is needed.

- Compare the entire diff to approved scope. Check ownership of writes, migrations, offline originals, pending edits, conflicts, interruption and rollback.
- Trace the real starting screen through success, cancellation, retry and restart. Compare screenshots, orientation, accessibility, nearby workflows, upgrade behavior and performance warnings.
- Review module boundaries, supported Eagle interfaces, data isolation, permissions, input handling, signing and update compatibility. Use [private reporting](../SECURITY.md) for sensitive details.
- Record reviewer role, base and head, run link, findings by severity with file and line, observable impact, reproduction, resolution and remaining hardware checks. Record a clear disposition even with no findings. Hold unresolved release blockers. Recheck changed scope and rerun the full Test Lab on a changed SHA.

Record the review in the PR or handover before [release verification](RELEASES.md). The independent reviewer cannot grant publication authority. Optional aids include Context7 for API documentation, Mobbin for UI references, Figma for large design explorations and Superpowers for focused debugging or verification. No plugin login is required.

## Galaxy A56 5G feedback

On the current Android release, open **Settings → Viewer & playback → Media diagnostics → Run test**. Use the [bundled synthetic samples](../apps/mobile-viewer/app/src/main/assets/diagnostics/) and a disposable library. Repeat the failing action from its original screen. Compare the viewer and feed, then rotate or resume once. The muted self-test cannot verify audio. Test sound and GIF stepping separately. See [Media health](MEDIA_HEALTH.md) and the [hardware checklist](KNOWN_ISSUES.md#v0104-device-acceptance).

Copy only relevant lines into the [bug form](https://github.com/Tintos-ui/WingShelf/issues/new?template=bug_report.yml) after checking for private content. No automatic uploads. Omit real media, file paths, addresses, identifiers and pairing data.

```text
Version / Android / refresh rate / mode (local, offline, live)
Starting screen → steps → expected → observed / repetitions
Synthetic clip / Played or error / decoder / first frame ms
Rendered / dropped / skipped / GIF ms per 1500 ms loop
Thermal or heap change if relevant / recovery after retry
```

Compare like-for-like runs. If a bundled clip also fails, record its decoder and error. If only a library item fails, check original bytes and compare local versus live access before attributing it to a codec. A successful synthetic run leaves actual hardware and real Eagle acceptance open.
