# WingShelf project status

Reviewed: **2026-12-21** · Released source: [`v0.8.9`](https://github.com/Tintos-ui/WingShelf/tree/v0.8.9).

## Stable baseline

| Component | Stable version |
| --- | --- |
| Android app | 0.8.9 (versionCode 809) |
| WingShelf Connect | 0.8.9 |

[Refinement & Quality of Life](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.9) is the stable release. Its APK, desktop plugin, signed update package, standalone manifest and checksums are listed on GitHub.

The release tag identifies the software baseline; subsequent documentation-only commits on main do not imply a new software version.

## v0.8.10 candidate

Independent local Android Trash, revised settings categories and direct Media Wall selection access are in development on the candidate branch. The currently published version remains v0.8.9 until Test Lab, production signature and packaging gates pass. Physical Eagle acceptance is still required.

## Implemented capabilities

| Area | Coverage |
| --- | --- |
| Android gallery and viewer | Adjustable masonry, organizing/drag, multi-selection, temporary galleries, media wall, fullscreen, swipe, pinch and Fit/Fill; compact selection controls, orientation-specific columns, startup and playback preferences. |
| Media | Images, GIFs, videos, configurable playback and bounded previews. Experimental GIF frame controls have decoder-dependent limits. |
| Library access | Paired-only LAN access, per-library settings, device management and incremental offline media sync. |
| Editing | Explicitly authorized metadata edits; durable offline journal, automatic/manual sync, conflict review, bulk tag assignment and additive/replacement tag paste. |
| Search & organization | Live text search including IME composition, case-insensitive tag filters, saved/pinned search profiles, completed-search history and additional file-property filters, recent tag suggestions, direct-tab Tag Manager, visual group editor, bounded merge/split and tag-assignment removal previews, dedicated Folder Manager, live nested folder refresh, local folder colors/icons, Quick Access, customizable shortcuts, and Home navigation. |
| Updates | Independent stable/beta checks, signed packages, guided manual desktop exit/restart, backup and recovery, Android system installer and paired-PC fallback. |

v0.8.9 extends the scoped read-only Trash reader with thumbnails, posters, original media streaming and the standard gallery viewer for available images, GIFs and videos. Eagle remains authoritative: Move to Trash is a native authorized operation, while restoration and permanent deletion remain desktop actions. No automatic purge or speculative mutations. Folder appearance and Quick Access preferences are device-local per paired library. See [CHANGELOG](../CHANGELOG.md) for all changes.

## Verification

- Linux, Node.js 24.24.0: `node --test --test-reporter=spec --test-concurrency=2 test/*.test.cjs test/*.test.mjs viewer/test/*.test.mjs` in `plugins/mobile-connect` — 125/125 tests passed on final source (synthetic fixtures). Two stale version assertions/fixtures were corrected before this clean run.
- Shared viewer asset synchronization: 18/18 match (`python scripts/sync_viewer_assets.py --check`).
- Linux, JDK 17: all eight host Java test suites compiled and passed with assertions enabled, SDK 35 stubs, real JSON/ZXing dependencies and a synthetic pairing QR. Host tests do not exercise platform APIs.
- Gradle 8.9, AGP 8.7.3, SDK 35: `gradle --offline --no-daemon :app:assembleDebug :app:assembleRelease` succeeded (73 tasks, 54 executed, 19 up-to-date). Manifest and packaged APK versions agree (0.8.9/809).
- APK aligned and verified with Android Build Tools 35; original signing certificate matched the previous v0.8.8 release APK. Plugin/application IDs unchanged. Both v0.8.8 and v0.8.9 desktop updaters verified the signed package and manifest, staged the upgrade and rejected tampered payloads and downgrades; native host verifier accepted the signed manifest using the original public key. All four artifact SHA-256 checksums verified.
- At release time, browser viewport acceptance could not run because the Chromium executable was unavailable. Actual Android/WebView layout, live Eagle format compatibility, media playback, pairing/offline-data retention and guided Windows update acceptance remain pending.

## Next focus

- Maintainer testing of v0.8.8 confirmed improved Tag Manager and nested folders but missing Trash thumbnails. Retest v0.8.9 on Android with current Eagle and disposable fixtures; validate Trash previews/playback, all contextual actions, settings, search and update retention. Keep [#9](https://github.com/Tintos-ui/WingShelf/issues/9) open until physical-device confirmation.
- Multi-Library Support is the planned v0.9.0 milestone; finalize design and obtain explicit development approval before implementation.
- Continue the [open device checks](KNOWN_ISSUES.md) and live [issues](https://github.com/Tintos-ui/WingShelf/issues) / [pull requests](https://github.com/Tintos-ui/WingShelf/pulls).

## Development infrastructure

[WingShelf Test Lab](TEST_LAB.md) runs builds, host tests, Virtual Eagle, Playwright visual and functional checks, two Android upgrade and WebView scenarios, performance comparisons and a separate evidence audit. Use the exact [Actions run](https://github.com/Tintos-ui/WingShelf/actions/workflows/test-lab.yml) and its `release-review` artifact for handover. This infrastructure change leaves the published app, signing identity and device acceptance status unchanged.
