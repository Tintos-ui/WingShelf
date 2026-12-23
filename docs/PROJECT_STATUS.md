# WingShelf project status

Reviewed: **2026-12-23** · Stable source: [`v0.8.11`](https://github.com/Tintos-ui/WingShelf/tree/v0.8.11) (`dea3e793a7e6a0df14fffc5dc7fad773a6ffe172`).

## Beta line

[v0.9.0 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.9.0) (Android 900 and Connect 0.9.0) ships [Multi-Library Support](MULTI_LIBRARY.md) from [`1964339f1`](https://github.com/Tintos-ui/WingShelf/commit/1964339f12a33cc3c0cd93734444704aac0064c6) on `release/beta`. The [development run](https://github.com/Tintos-ui/WingShelf/actions/runs/51158492476) passed 222 checklist entries. After addressing Maven rate limits and emulator cold-start issues, the [full integration run](https://github.com/Tintos-ui/WingShelf/actions/runs/51163280501) passed 223 checks. It covers 141 Node tests, 11 JVM suites, 22 test-system checks, eight browser flows, six visual comparisons, a 20,000-record performance fixture and populated upgrades from v0.8.11 on API 34 and 35.

The original signing identity and signed Beta manifest were verified. All five public assets matched the checked files byte for byte. Both update managers selected the prerelease on Beta only. Stable remains v0.8.11. See [known issues](KNOWN_ISSUES.md) for physical acceptance.

### Unreleased development

The [0.9.3 development branch](https://github.com/Tintos-ui/WingShelf/tree/develop/v0.9.3) adds [Library Insights](LIBRARY_INSIGHTS.md), read-only suggestions and previews. The published Beta remains unchanged.

The [0.9.1 development branch](https://github.com/Tintos-ui/WingShelf/tree/develop/v0.9.1) adds [manual sync, confirmed imports and the native plugin bridge](MOBILE_IMPORT.md). The earlier [234-check run](https://github.com/Tintos-ui/WingShelf/actions/runs/51169956976) covered staging and Virtual Eagle only. Check the Test Lab for each subsequent commit. The native bridge requires separate real-host acceptance in [#15](https://github.com/Tintos-ui/WingShelf/issues/15). Later development can proceed independently on the tested Android foundations. No publication is implied.

The [0.9.2 development branch](https://github.com/Tintos-ui/WingShelf/tree/develop/v0.9.2) adds a [local Metadata Inspector](METADATA_INSPECTOR.md) and a populated predecessor upgrade check on both emulator profiles. Physical file samples and the cumulative import acceptance gate remain open.

The [Test Lab run for 0.9.1](https://github.com/Tintos-ui/WingShelf/actions/runs/51203555166) passed [244 checks](https://github.com/Tintos-ui/WingShelf/actions/runs/51203555166/artifacts/17608508275) at [`e03cb6772`](https://github.com/Tintos-ui/WingShelf/commit/e03cb67721541d4e0ddc0f191c17675c79ab95e6). Both emulator profiles and the independent evidence audit passed. These checks use synthetic data.

The [Test Lab run for 0.9.2](https://github.com/Tintos-ui/WingShelf/actions/runs/51205205359) passed [246 checks](https://github.com/Tintos-ui/WingShelf/actions/runs/51205205359/artifacts/17608534495) at [`06977b947`](https://github.com/Tintos-ui/WingShelf/commit/06977b9474326f4eb85d9cbaa7e5b27c0b54f77d). Both emulator profiles and the independent evidence audit passed. These checks use synthetic data.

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
- Resolve [the v0.9.1 import blocker](https://github.com/Tintos-ui/WingShelf/issues/15) before publishing the [Beta sequence](ROADMAP.md#v09x--approved-beta-development-sequence). Stable stays at v0.8.11 pending separate approval.

## Development infrastructure

[WingShelf Test Lab](TEST_LAB.md) runs builds, host tests, Virtual Eagle, Playwright visual and functional checks, two Android upgrade and WebView scenarios, performance comparisons and a separate evidence audit. Use the exact [Actions run](https://github.com/Tintos-ui/WingShelf/actions/workflows/test-lab.yml) and its `release-review` artifact for handover. Production signing and physical-device acceptance remain separate.
