# WingShelf Test Lab

The approved cloud-first test infrastructure lives in this public repository. Phase 1 uses standard GitHub-hosted Ubuntu runners, with no paid runner or external test service required. No local maintainer device is needed for routine CI. CI artifacts are public-safe synthetic test results and unreleased builds; they are not update packages.

## Phase 1: reproducible build and CI

The [Test Lab workflow](../.github/workflows/test-lab.yml) runs on pushes to main and development, CI and documentation branches, pull requests, and manual dispatch. Two independent jobs verify:

- Core: all existing Node tests at concurrency 2, shared viewer asset equality, source version consistency, deterministic plugin packaging and ZIP integrity.
- Android: SDK 35 (AGP default Build Tools 34 and APK verification tools 35), JDK 17, checksum-verified Gradle 8.9 wrapper, all JVM host suites with assertions enabled, debug and unsigned release builds, APK identities and version metadata, and the debug APK signature. Real JSON and ZXing JARs are pinned by SHA-256; the SDK JAR supplies Android stubs, not platform behavior.

The jobs emit logs, checksums and job summaries; artifacts expire after 14 days. Debug APKs use a disposable debug signing identity and cannot update the official installation. Unsigned release APKs are compilation evidence only. No signing secrets, real Eagle data, release publication or deployment occur in CI. Workflow actions are pinned to full commit SHAs and have read-only repository permissions.

### Run the checks manually in a development environment

From the repository root, with Node 24.24.0, Python 3.12, JDK 17 and Android SDK Platform/Build Tools 35 installed:

```sh
(cd plugins/mobile-connect && node --test --test-reporter=spec --test-concurrency=2 test/*.test.cjs test/*.test.mjs viewer/test/*.test.mjs)
python scripts/sync_viewer_assets.py --check
python scripts/ci/check_versions.py
python scripts/package_plugin.py
bash scripts/ci/android-host-tests.sh
(cd apps/mobile-viewer && ./gradlew --no-daemon :app:assembleDebug :app:assembleRelease)
```

The host script uses an isolated temporary directory and creates the synthetic QR from the actual desktop QR generator. It executes each `*Test.java` main with `-ea` and reports the total. For offline development, set `HOST_TEST_DEPS_DIR` to a directory containing the two pinned JARs; their checksums are still checked. SDK and JDK must already be installed. Gradle dependencies must be available online or cached for an offline build.

### Evidence and integration rules

Inspect the exact commit's GitHub Actions job status before merging. Distinguish passed, failed, skipped and unexecuted tests. A successful host build is not device or visual acceptance. Never weaken a test, change a reference or disable an authorization check to make CI green. Record outstanding coverage and any infrastructure failure. Release publication and production-signature verification remain separate and require maintainer approval.

## Approved expansion (not implemented in phase 1)

1. Playwright browser and visual regression tests, with approved reference images.
2. Expand the existing synthetic Eagle fixture into a reproducible Virtual Eagle environment, preserving actual WingShelf Connect authentication and contract checks.
3. Android emulator instrumentation with Espresso-Web and UI Automator, then representative device profiles and upgrade tests with separate test signing.
4. Release quality gates, evidence-backed per-feature acceptance lists and bounded AI diagnosis/fix/retest loops within explicitly approved development tasks.
5. Performance baselines and broader device coverage. Physical cloud devices or paid infrastructure require a separate decision.

See [development](DEVELOPMENT.md), [known issues](KNOWN_ISSUES.md) and [project status](PROJECT_STATUS.md). This infrastructure change does not increment WingShelf's version or replace published release assets.
