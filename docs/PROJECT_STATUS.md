# WingShelf project status

Reviewed: **2026-12-30** · Stable source: [`v0.8.11`](https://github.com/Tintos-ui/WingShelf/tree/v0.8.11) (`dea3e793a7e6a0df14fffc5dc7fad773a6ffe172`).

## v0.10.4 in development

The [development branch](https://github.com/Tintos-ui/WingShelf/tree/develop/v0.10.4) contains Android build 906 and Connect 0.10.4. The public Beta remains v0.10.3 and Stable remains v0.8.11. See the [change list](../CHANGELOG.md), [verification plan](../test-lab/versions/0.10.4.json) and [remaining hardware checks](KNOWN_ISSUES.md#v0104-device-acceptance). No publication or production signing is part of this development pass.

The [first complete Android 17 run](https://github.com/Tintos-ui/WingShelf/actions/runs/52825953236) on [ba3f56e](https://github.com/Tintos-ui/WingShelf/commit/ba3f56e7a66a23b48c5ac88231902b0ee414aa27) passed all [291 checklist entries](https://github.com/Tintos-ui/WingShelf/actions/runs/52825953236/artifacts/18272251832). Rechecking the downloaded evidence reproduced the audit. All four gallery and tag comparisons matched exactly. Android captures showed the media during the tested interactions. The emulator logged Chromium texture messages without a visible failure in the captures. No performance threshold was exceeded. Review each subsequent commit independently.

Local preflight on 2026-12-30 passed 199 Node tests (`npm test` in the plugin), 22 JVM suites (`bash scripts/ci/android-host-tests.sh`), 28 test-system checks (`python3 -m unittest discover -s scripts/ci -p 'test_*.py'`), seven browser checks (Chromium 131, [browser instructions](../plugins/mobile-connect/viewer/test/browser/README.md)) and the viewer copy check (`python3 scripts/sync_viewer_assets.py --check`). These checks are independent of the installed-APK run on the [development branch](https://github.com/Tintos-ui/WingShelf/actions/workflows/test-lab.yml?query=branch%3Adevelop%2Fv0.10.4). Check its exact commit and audit before handover.

A loopback integration exercise used a disposable Virtual Eagle service and a test-only loopback address allowance. It imported two selected originals, restored a deliberately truncated clip over HTTP while keeping a local note, then added the other three originals. A repeat comparison found all five. A separate two-way link exercise checked upload, download, editing and repeat comparisons.

A separate synthetic FFmpeg and JVM exercise identified MP4, M4V, MOV, WebM, MKV, AVI, FLV, OGV, 3GP, 3G2, animated GIF and animated WebP. The MP4 and M4V samples had identical bytes. All eleven distinct originals matched byte for byte after ZIP restore. Decoder support and performance require separate evidence.

## [v0.10.3 cumulative Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.3)

Android code 905 and Connect 0.10.3 combine all four v0.10.x milestones in one public prerelease. Stable remains v0.8.11. See the [change history](../CHANGELOG.md) for user guides and [open checks](KNOWN_ISSUES.md) for hardware acceptance.

The [Test Lab run](https://github.com/Tintos-ui/WingShelf/actions/runs/52798588955) on [9bcf81d7e](https://github.com/Tintos-ui/WingShelf/commit/9bcf81d7ea5981e7d623575c6ae96e767d9ae597) passed all [292 checklist entries](https://github.com/Tintos-ui/WingShelf/actions/runs/52798588955/artifacts/18262181014). The independent audit matched the raw evidence. Coverage includes 190 Node tests, 20 Java suites, 26 test-system checks, eight browser flows, six visual comparisons, a 20,000-item performance fixture and Android API 34 and 35 upgrades from Stable, the preceding Beta and the prior development baseline. The Android stages exercise standalone import, both Web capture entry points, the immersive feed and local video decoding.

A separate JVM exercise imported 250 generated JPEG, PNG and GIF originals, detected ten renamed duplicates and verified every original byte for byte in the source and ZIP-restored libraries. A local HTTP test against Virtual Eagle covered uploads, downloads, metadata edits and repeat comparisons. See the [on-phone checklist](KNOWN_ISSUES.md#on-phone-acceptance-for-v0103).

The production signing identity, update manifest, deterministic plugin package and checksums were verified. All five public assets matched the signed release files. Android and Connect select v0.10.3 on Beta and exclude it on Stable. [Real Eagle acceptance](https://github.com/Tintos-ui/WingShelf/issues/15) remains open.

## Previous Beta releases

### v0.9.4 cumulative Beta

The [integration run](https://github.com/Tintos-ui/WingShelf/actions/runs/52628518702) passed all [267 checklist entries](https://github.com/Tintos-ui/WingShelf/actions/runs/52628518702/artifacts/18190602235) on [`aaecb994c`](https://github.com/Tintos-ui/WingShelf/commit/aaecb994cca9b6ced3bf60123e61d52cfcc4412d). The independent audit matched the raw evidence. Coverage includes 179 Node tests, 15 JVM suites, 25 test-system checks, eight browser flows, six visual comparisons, a 20,000-item performance fixture and Android API 34 and 35 upgrades from v0.8.11, v0.9.0 and the v0.9.3 development build.

The original Android signer, package identity and signed Beta manifest passed verification. All five public downloads matched the verified files byte for byte. Both Android and Connect selected v0.9.4 from the public feed only on Beta.

[v0.9.4 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.9.4) was published on 2026-12-29. It includes the work from v0.9.1 through v0.9.3. Those milestones have no separate releases. The real Eagle import check in [#15](https://github.com/Tintos-ui/WingShelf/issues/15) remains open and is required before a Stable release of these features. The recorded tests use synthetic data.

| Branch | Scope | Verified development commit | Test Lab and independent audit |
| --- | --- | --- | --- |
| [develop/v0.9.1](https://github.com/Tintos-ui/WingShelf/tree/develop/v0.9.1) | [Manual sync and confirmed imports](MOBILE_IMPORT.md) | [`e03cb6772`](https://github.com/Tintos-ui/WingShelf/commit/e03cb67721541d4e0ddc0f191c17675c79ab95e6) | [244 checks](https://github.com/Tintos-ui/WingShelf/actions/runs/51203555166) · [evidence](https://github.com/Tintos-ui/WingShelf/actions/runs/51203555166/artifacts/17608508275) |
| [develop/v0.9.2](https://github.com/Tintos-ui/WingShelf/tree/develop/v0.9.2) | [Metadata Inspector](METADATA_INSPECTOR.md) | [`06977b947`](https://github.com/Tintos-ui/WingShelf/commit/06977b9474326f4eb85d9cbaa7e5b27c0b54f77d) | [246 checks](https://github.com/Tintos-ui/WingShelf/actions/runs/51205205359) · [evidence](https://github.com/Tintos-ui/WingShelf/actions/runs/51205205359/artifacts/17608534495) |
| [develop/v0.9.3](https://github.com/Tintos-ui/WingShelf/tree/develop/v0.9.3) | [Library Insights and read-only previews](LIBRARY_INSIGHTS.md) | [`24b940f19`](https://github.com/Tintos-ui/WingShelf/commit/24b940f195d705baec4c59cd55deb2686ae0af61) | [255 checks](https://github.com/Tintos-ui/WingShelf/actions/runs/51209114556) · [evidence](https://github.com/Tintos-ui/WingShelf/actions/runs/51209114556/artifacts/17609704727) |
| [develop/v0.9.4](https://github.com/Tintos-ui/WingShelf/tree/develop/v0.9.4) | [Media Feed](MEDIA_FEED.md) | [`52047077d`](https://github.com/Tintos-ui/WingShelf/commit/52047077d3b6b4da9443560fcd6076aa55f83e94) | [267 checks](https://github.com/Tintos-ui/WingShelf/actions/runs/51211906380) · [evidence](https://github.com/Tintos-ui/WingShelf/actions/runs/51211906380/artifacts/17612317776) |

Both emulator profiles passed the recorded runs. The direct upgrade from the prior development commit joins the Stable and published Beta checks starting with v0.9.2. Debug artifacts are not update packages. See [known issues](KNOWN_ISSUES.md) for diagnostic findings and device acceptance.

### v0.9.0 Beta

[v0.9.0 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.9.0) (Android 900 and Connect 0.9.0) ships [Multi-Library Support](MULTI_LIBRARY.md) from [`1964339f1`](https://github.com/Tintos-ui/WingShelf/commit/1964339f12a33cc3c0cd93734444704aac0064c6) on `release/beta`. The [development run](https://github.com/Tintos-ui/WingShelf/actions/runs/51158492476) passed 222 checklist entries. After addressing Maven rate limits and emulator cold-start issues, the [full integration run](https://github.com/Tintos-ui/WingShelf/actions/runs/51163280501) passed 223 checks. It covers 141 Node tests, 11 JVM suites, 22 test-system checks, eight browser flows, six visual comparisons, a 20,000-record performance fixture and populated upgrades from v0.8.11 on API 34 and 35.

The original signing identity and signed Beta manifest were verified. All five public assets matched the checked files byte for byte. Both update managers selected the prerelease on Beta only. Stable remains v0.8.11. See [known issues](KNOWN_ISSUES.md) for physical acceptance.

## Stable baseline

| Component | Stable version |
| --- | --- |
| Android app | 0.8.11 (versionCode 811) |
| WingShelf Connect | 0.8.11 |

[Trash & Storage Management](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.11) is the stable release. The original signer, APK, desktop plugin, signed update package, standalone manifest and checksums were verified. The release tag identifies the software baseline; subsequent documentation-only commits do not imply a new version.

## v0.8.11 scope

The local Android Restore now includes explicitly restored local-only media in connected All Media, with a Local badge, without changing Eagle Trash. The release includes Trash search, type filtering, name/date/size sorting, direct detail restoration, per-item/folder/permanent-deletion exclusion management, and a read-only storage overview with safe temporary preview clearing. Offline or unavailable exclusion entries display their IDs; connected authorized metadata supplies names and thumbnails.

## Implemented capabilities

| Area | Coverage |
| --- | --- |
| Android gallery and viewer | Adjustable masonry, organizing/drag, multi-selection, temporary galleries, media wall, fullscreen, swipe, pinch and Fit/Fill; compact selection controls, direct Media Wall action, six settings categories, orientation-specific columns, startup and playback preferences. |
| Media | Images, GIFs, videos, configurable playback and bounded previews. Experimental GIF frame controls have decoder-dependent limits. |
| Library access | Paired-only LAN access, per-library settings, device management and incremental offline media sync; independent local Trash with durable exclusions, playback, search, filters, sorting, direct restoration and final deletion; individual exclusion management and on-device storage overview. |
| Editing | Explicitly authorized metadata edits; durable offline journal, automatic/manual sync, conflict review, bulk tag assignment and additive/replacement tag paste. |
| Search & organization | Live text search including IME composition, case-insensitive tag filters, saved/pinned search profiles, completed-search history and additional file-property filters, recent tag suggestions, direct-tab Tag Manager, visual group editor, bounded merge/split and tag-assignment removal previews, dedicated Folder Manager, live nested folder refresh, local folder colors/icons, Quick Access, customizable shortcuts, and Home navigation. |
| Updates | Independent stable/beta checks, signed packages, guided manual desktop exit/restart, backup and recovery, Android system installer and paired-PC fallback. |

Since v0.8.10 WingShelf uses an independent local Android Trash. Secure local media first, request a connected Eagle move only with authorization, and retain durable per-library exclusions. Local restore and permanent deletion never change the desktop Trash. Items moved directly to Eagle Trash are not imported. No automatic purge. See [CHANGELOG](../CHANGELOG.md) for all changes.

## Verification

- Exact released commit: [Test Lab run 50942991739](https://github.com/Tintos-ui/WingShelf/actions/runs/50942991739), all seven jobs passed. The [full checklist and independent evidence audit](https://github.com/Tintos-ui/WingShelf/actions/runs/50942991739/artifacts/17499851346) confirm 216 entries, 136 Node tests, ten Java suites, 21 audit checks, eight browser flows, six unchanged visual comparisons and both Android API 34/35 scenarios. The first run exposed an unrelated Messages-app ANR and a shell stdin issue that skipped a subsequent device stage; the audit rejected it. The shell was corrected and the complete workflow rerun on the new commit.
- Both emulators upgraded from v0.8.10 using the lab signing identity. Pairing, offline data, connected and disconnected Trash, connected Restore, authenticated exclusion names and previews, individual allowance and cache-clear retention passed. UI screenshots were reviewed. API 35 renderer exits occurred during teardown after completed interactions. Host sync-planning median increased 21.6% (5.24 to 6.37 ms) in the final run; the immediately preceding identical application build measured a 0.8% decrease. This advisory variance and the teardown warnings are recorded for monitoring, not physical-device performance claims.
- The original APK signer, application identity, version/code, alignment, all four payload checksums, desktop verification, deterministic plugin rebuild and signed manifest/package checks passed via `scripts/ci/verify_release.py --channel stable`. The two builds were byte-identical. All five published GitHub asset digests match the verified bytes. The exact already-tested commit was fast-forwarded into main and tagged without a source change.

## Next focus

- Check the signed v0.9.0 upgrade, real QR pairing, scope and offline fallback on a physical Android device with disposable test libraries. Include the offline Trash flow. The historical [preview issue](https://github.com/Tintos-ui/WingShelf/issues/9) is closed.
- Complete the real-host import tests in [#15](https://github.com/Tintos-ui/WingShelf/issues/15) with two disposable libraries. Keep the import permission off for production libraries until verified.

## Development infrastructure

[WingShelf Test Lab](TEST_LAB.md) runs builds, host tests, Virtual Eagle, Playwright visual and functional checks, two Android upgrade and WebView scenarios, performance comparisons and a separate evidence audit. Use the exact [Actions run](https://github.com/Tintos-ui/WingShelf/actions/workflows/test-lab.yml) and its `release-review` artifact for handover. Production signing and physical-device acceptance remain separate.
