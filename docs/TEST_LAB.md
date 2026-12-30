# WingShelf Test Lab

[Open GitHub Actions](https://github.com/Tintos-ui/WingShelf/actions/workflows/test-lab.yml) and select the run for the exact commit. The [workflow](../.github/workflows/test-lab.yml) runs on pushes to every branch, pull requests and manual dispatch. Superseded runs on the same ref are cancelled. Use a complete run for each candidate, including the final commit on main. A PR run checks GitHub's proposed merge commit.

The lab uses standard GitHub-hosted Ubuntu runners, with read-only repository permissions, pinned Actions and no paid test service or model API. It needs no maintainer workstation, personal phone, desktop library, production pairing or signing key. Debug APKs use ephemeral test signing. The release build in CI is unsigned. Artifacts expire after 14 days. Record the run, SHA, reviewed findings and remaining checks in the handover before expiry.

For a new verification after a failure, start a fresh run on the exact commit. An individual job retry is useful for diagnosis, but multiple attempts can produce identically named artifacts and the download step may select the earlier one. Never combine checklists or evidence from different attempts.

## Planned Android reference profile

For [v0.10.4](ROADMAP.md#v0104-planning), target the [Galaxy A56 5G](https://www.samsung.com/de/smartphones/galaxy-a/galaxy-a56-5g-awesome-lightgray-128gb-sm-a566bzaaeub/) on [Android 17 with One UI 9](https://doc.samsungmobile.com/SM-A566B/033308250424/deu.html). The existing workflow below still runs API 34 and 35 with hardware video decoding and audio output disabled.

- Replace the recurring older Android profiles with two complementary [API 37](https://developer.android.com/about/versions/17/setup-sdk) runs at 1080 × 2340 in both orientations. Cover a clean offline library and an upgrade with populated libraries, pairing, offline originals and pending edits. Retain shared smoke checks. Update job identifiers, artifact names, scenario mapping, reporting and audit tests together so a missing run fails review.
- Open the same synthetic clip directly, tap **Play** and assert distinct rendered frames before opening any tools. Repeat with a local import, an offline Eagle download and the live source. Check seek, pause, return from background, rotation, rapid feed swipes and a library switch. Exercise truncated media, unsupported tracks and a temporary source failure. Verify recovery and byte preservation.
- Use a GIF with variable frame delays, transparency and partial updates. Check pause on a known frame, resume, stepping, loop timing, poster mode and resource use after repeated scrolling.
- Keep the disposable emulator driver separate from physical tests. On the A56, record the OS build and actual decoder, first-frame delay, dropped frames, audio sync and sustained GIF timing at supported refresh rates. Include Samsung keyboard paste and memory and thermal behavior. Prefer a local self-check with synthetic fixtures and no access to personal libraries. Only physical results count as Samsung hardware evidence.

## What to read before handover

1. Require success of every job and the final **Release checklist and independent evidence audit**. Expand **Full audited checklist** in the run summary or download the **release-review** artifact. Very large lists are available only in the artifact.
2. Read `full-checklist.md` and `audit.json`. Check the tested SHA, the previous release, `changed-files.txt`, the approved scope and the feature mappings. A checklist entry may be a test case, a suite, a measurement, a build or a coverage check. The total is not an individual test count.
3. Inspect the browser reference/candidate/difference images and both Android profiles, especially changed UI. Investigate performance warnings. Check that release-specific features have meaningful assertions. A passing run cannot determine whether the specification itself is complete.
4. Link the reviewed run and long checklist in Development and Testing. Summarize the passed automation, unresolved engineering work and compact hands-on list in `acceptance.md` separately. Report a blocked candidate with the failed evidence. Never ask the maintainer to repeat automated tests as a substitute for fixing CI.
5. Verify the actual signed files in the [controlled release process](RELEASES.md). Obtain explicit approval before publication. Physical acceptance follows the established release procedure.

### Version plan

The developer or agent implementing a new version creates `test-lab/versions/X.Y.Z.json` in the same branch. Follow [the 0.8.9 example](../test-lab/versions/0.8.9.json). Keep the old plans for historical context.

- Set `version` to the plugin and Android version and `from` to the highest prior merged release tag with a lower Android version code.
- For each approved change, add a unique `name`, relevant automated `tests` and the remaining device or integration check in `device`. For fully automated cases, set `device` to `null` and explain the evidence in `automatedOnlyReason`. These cases produce no manual task. Write new tests for new behavior and for bugs reproduced while developing. Include regressions of related existing behavior. Use public-safe examples.
- Use the group identifiers shown in the full checklist, such as `node:virtual-eagle.test.mjs`, `java:OfflineSyncTest`, `browser:trash`, `device:retention`, `visual:compact/gallery` and `performance:filter`. Both emulators must pass a device group. A mapping establishes which evidence to review. It cannot certify unasserted behavior.
- Missing plans, stale versions, unknown groups, duplicate entries and incomplete automated evidence block handover. Review the version plan whenever scope changes. Keep genuine physical checks short and specific.

### Feature scenario review (required from v0.8.11)

Before implementing a feature, define its observable success conditions and review it from six perspectives: happy path; operating contexts (connected/offline, pairing, active library, views); meaningful variants (single/multi-selection, formats, filters and layout); safety (permissions, cancellation and conflicts); recovery (restart, retry, sync, reconnect); adjacent workflows (navigation, editing and existing data). Select applicable equivalence classes and high-risk combinations rather than blindly executing a Cartesian product. A case must state the action, the expected user-visible outcome and its evidence. Explain non-applicable perspectives; do not mark untested cases as passing. Include the user's actual starting screen and verify the outcome from that same screen, including after transitions.

Each feature in the version plan has a `coverage` object with six named keys (`happy-path`, `contexts`, `variants`, `safety`, `recovery`, `interactions`). Each contains one or more objects with `scenario`, `expected`, and `evidence` (a mapped test group, `physical`, or `not-applicable` with `reason`). The checklist validates the coverage structure and the raw evidence; the reviewer remains responsible for ensuring the tests actually assert the described behavior. A green run verifies only the tested expectations, not completeness of the design.

Use lightweight unit/contract tests for high-value regression checks that should run every version. Keep the expensive end-to-end feature coverage opt-in through `deviceStages` in the version plan: each entry has `stage` (instrumentation method), `check` (evidence identifier), `phase` (`connected` or `offline`). Both emulator profiles execute selected stages and the audit requires their actual instrumentation logs. Future plans opt into a stage only when relevant. Retain the general smoke matrix for builds, pairing, upgrade, browsing, offline data and essential Trash behavior. Do not copy every exhaustive version-specific scenario into that matrix. In v0.8.11, `localTrashConnected` reproduces the reported restore gap; the compact overlay tests remain as regression coverage. The managementConnected stage checks per-item exclusion allowance, native storage panels and safe preview-cache clearing; both screens are captured as evidence.

### Diagnosis and correction

During an approved development assignment, the agent checks the failed job and raw artifacts, reproduces the problem with neutral fixtures, adds regression coverage, fixes the cause in scope, then pushes and checks the full new run. Recheck the changed files and screenshots after each correction. Record recurring infrastructure failures. Escalate when progress stops or a product, security, cost or scope decision is needed. A rerun alone does not explain an intermittent failure. Never weaken a test, change an expected image automatically or suppress a WingShelf crash to pass CI.

The workflow checks evidence automatically. AI diagnosis and edits run in the authorized development session. GitHub Actions has no write access, AI key, signing credentials or publication step. The audit is a workflow job and a handover requirement. Repository branch protection is administered separately.

## Test coverage and artifacts

| Phase | Evidence | What it exercises |
| --- | --- | --- |
| 1 · Core and builds | `core-verification`, `android-verification` | All current Node suites and CI self-tests, synchronized assets, versions, deterministic plugin packaging, JVM host suites with assertions, debug and unsigned release builds, APK identities and debug signature |
| 2 · Browser | `browser` | Playwright in Chrome, three mobile viewports, gallery and Tag Manager renderings, search history, inline edits, media decoding and selection, read-only Trash and a deliberate layout failure |
| 3 · Virtual Eagle | Node XML, browser and device logs | Real WingShelf Connect running on loopback with isolated media, simulated Eagle APIs and disposable pairing. Separate tests cover permissions, overlapping IDs, revocation, conflicts, partial writes and network errors |
| 4 · Android | `device-34`, `device-35` | Fresh x86_64 Pixel 2 and Pixel 6 emulator profiles. Install the previous debug build, pair through the app transport, sync, seed a pending edit, upgrade in place, check stored state and exercise the live and disconnected UI |
| 5 · Review | `release-review` | Per-case JSON and Markdown, separate raw evidence audit, changed file inventory, engineering follow-up and version-specific device checklist |
| 6 · Performance | `performance` | A fixed reference versus the candidate on the same runner, using 20,000 synthetic records. Catalog, first page, filter, GIF composition, sync planning and process memory |

### Evidence boundaries

- [Virtual Eagle](../plugins/mobile-connect/viewer/test/virtual-eagle.mjs) uses demo, protected, secondary, edge, gallery and stress profiles. The gallery has 75 playable items. Stress data above the five demo items is metadata only. Real Eagle paths, indexing and Desktop behavior still need a disposable real library. [Issue #9](https://github.com/Tintos-ui/WingShelf/issues/9) remains a practical check.
- [Browser tests](../plugins/mobile-connect/viewer/test/browser/README.md) simulate Android bridge acknowledgements and organization state. The reference is rendered from a fixed historical source commit in the same browser. Gallery and Tag Manager use a 12-level channel tolerance and a 0.1% changed-pixel limit. A 36-pixel toolbar displacement must fail. Review intentional changes before updating both the source reference and audit pin. Historical versioned browser scripts are not additional passing tests.
- UI Automator drives native controls, Back and rotation. Espresso-Web opens a tile in the installed app. Tests exercise Android encrypted pairing storage, offline files, sync preferences and the pending journal. PNG checks distinguish gallery, original and loading states using the fixture colors. Review layout manually too. Android camera scanning, real hardware rendering, IME behavior, haptics, vendor-specific codecs and production signing are separate. Only the first upgraded launch may dismiss an Android system ANR dialog for Pixel Launcher or com.google.android.googlesdksetup, once each, after matching the exact title and both actions. The audit reports each recovery separately and rejects other dismissals, app ANRs and renderer crashes during interaction. Renderer exits during teardown are flagged for review.
- The standalone scenario recreates the activity and switches back to the paired library. Debug builds record WebView creation and destruction without any library data. For each closed view the audit accepts one code -1 exit for the same app process after destruction and before creation of its replacement, with a warning. A missing destruction marker, an exit while active or a second exit in the same interval blocks the handover.
- Benchmark samples alternate the reference and candidate over three rounds. Each has two warmups and seven measurements per timed metric. Memory uses one peak per process. Report median and p95. A median increase over 20% and over 1 ms or 5 MiB raises a review warning. Invalid results block the workflow. Host timing is not phone latency, battery life or frame rate.
- The second pass reads the raw inputs again. It checks revision markers, job outcomes, discovered test inventories, skips, instrumentation logs, version codes, packages and bundled assets, screenshot contents, pixel differences, raw measurements, scope and checklist consistency. This detects missing or contradictory evidence. It is not a second model, a trusted signer or a substitute for code review.
- Use only ephemeral synthetic pairing data. Keep credentials, raw network traces, device dumps, private paths and library data out of artifacts. The Android driver requires a fresh emulator on a hosted runner and limits diagnostic logs to the app UID. Never run it against an installed personal copy.

## Reproducing individual checks

Use a full checkout with tags. CI pins Node 24.24.0, Python 3.12.8 and JDK 17. Android uses SDK 35, Build Tools 34 and 35 and the checksum-verified Gradle 8.9 wrapper. Browser playback needs Chrome with H.264. Run from the repository root in an isolated environment.

```sh
python -m pip install playwright==1.58.0 Pillow==11.2.1
(cd plugins/mobile-connect && node --test --test-reporter=spec --test-concurrency=2 test/*.test.cjs test/*.test.mjs viewer/test/*.test.mjs)
python -m unittest discover -s scripts/ci -p 'test_*.py' -v
python scripts/sync_viewer_assets.py --check
python scripts/ci/check_versions.py
python scripts/package_plugin.py
bash scripts/ci/android-host-tests.sh
(cd apps/mobile-viewer && ./gradlew --no-daemon :app:assembleDebug :app:assembleRelease)
python plugins/mobile-connect/viewer/test/browser/lab.py
node scripts/ci/performance.mjs
```

For offline JVM tests, set `HOST_TEST_DEPS_DIR` to the directory holding the pinned JSON and ZXing JARs. The script verifies their hashes. For the entire matrix and evidence audit, use **Run workflow** on the exact branch. See [development](DEVELOPMENT.md) and [known issues](KNOWN_ISSUES.md).

## Multi-Library Support · v0.9.0 Beta

The opt-in multiLibraryConnected and multiLibraryOffline stages use independent Virtual Eagle endpoints with overlapping IDs. Seed the old installation with a journal, saved search, folder pin, exclusion, downloads and Trash. Verify the in-place upgrade, second pairing, read-only permissions, switching during sync, stale generation, offline restart, gallery identity and distinct local data. Review libraries-live.png, library-navigation.png, libraries-offline.png and library-secondary.png in each device artifact. The test passes a synthetic decoded pairing URL to the normal handler. Camera focus and real desktop switching still need a device.

## Android import evidence (0.9.1 development)

The [0.9.1 plan](../test-lab/versions/0.9.1.json) requires both the direct v0.8.11 upgrade and the v0.9.0 upgrade on each fresh CI emulator. The Android import stages drive the review, cancellation and synthetic transfer, compare the transferred bytes and metadata, then reopen the offline queue in a new process. Picker results come from an instrumentation monitor with MediaStore fixtures. Actual device pickers, OEM providers and real Eagle writes are separate acceptance checks. A successful synthetic audit does not release the [production import gate](MOBILE_IMPORT.md).

### Upgrade evidence for cumulative development candidates

From 0.9.2 each plan pins the exact prior development commit as `developmentFrom`. The two clean emulator jobs build that ancestor and verify an in-place update with a populated pairing, offline store, journal and confirmed private import. The lab separately tests the direct Stable upgrade and the published Beta named in `from`. A development build does not stand in for a published tag. The independent audit verifies the ancestry, actual version codes, individual instrumentation results and app logs for every path. These APKs use the disposable lab signing identity.

### API 34 and 35 cold start

The Google APIs image may restart its persistent services during first boot. Before installing any APK, the disposable driver waits for a new persistent process to settle for 12 seconds or until the emulator reaches three minutes of uptime. No device service is disabled. A process death in any test still fails the job. Inspect the sanitized Android activity events in the failed device artifact for an explicit cause.

On API 35, wait until at least two minutes of uptime even if the service restarts earlier. The [initial pinned run](https://github.com/Tintos-ui/WingShelf/actions/runs/52622138315) captured an unresponsive Pixel Launcher during the second upgrade at first boot. The same checks for system dialogs and application errors remain in effect.

### Media Feed coverage

The [0.9.4 plan](../test-lab/versions/0.9.4.json) adds connected and offline feed stages after the standard gallery and upgrade checks. Inspect the active image, GIF, video, landscape and offline screenshots from each profile. The independent audit requires both stages, correct dimensions and rendered Mountain and Coast frames. Review motion and navigation through the instrumentation assertions as well. A static frame alone cannot prove playback.

Both hosted emulators lost their ADB connection during the connected feed stage in [run 52615024225](https://github.com/Tintos-ui/WingShelf/actions/runs/52615024225). [API 35 disconnected again](https://github.com/Tintos-ui/WingShelf/actions/runs/52618977886/attempts/1) with software decoding. The underlying cause is unconfirmed. Use SwiftShader with Vulkan disabled and request Android software video decoding on these runners. The same video must play, advance and stop on navigation. Hardware codec behavior still needs a physical phone. An unavailable emulator at cleanup fails the job. The host retains fixed feed stage markers and memory counters for diagnosis.

On [Emulator 37.3.10](https://github.com/Tintos-ui/WingShelf/actions/runs/52620544834) the API 35 host recorded the GIF marker and lost the device before the video marker. Pin the emulator binary to 36.3.10 (build 14472402) on both profiles while keeping the same Android system images. Check the feed on both profiles before changing this pin.

[Both profiles disconnected](https://github.com/Tintos-ui/WingShelf/actions/runs/52623612544) at the GIF-to-video transition with the direct SwiftShader GLES backend. Route GLES through ANGLE on SwiftShader and wait for the video frame callback before taking the playback screenshot. The device log records selection, playback, presentation and capture separately.

The [API 35 failure capture](https://github.com/Tintos-ui/WingShelf/actions/runs/52626877302) showed text selection on the Playback tab during test setup. Use Espresso-Web for the tab and checkboxes. For touch actions, queue release immediately after touch down and verify the result. The gallery menu requires a trusted click and an open dialog before entering the feed.
