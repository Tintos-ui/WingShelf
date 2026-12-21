# WingShelf project status

Reviewed: **2026-12-21** · Released source: [`v0.8.8`](https://github.com/Tintos-ui/WingShelf/tree/v0.8.8).

## Stable baseline

| Component | Stable version |
| --- | --- |
| Android app | 0.8.8 (versionCode 808) |
| WingShelf Connect | 0.8.8 |

[Refinement & Bug Fixes](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.8) is the stable release. Its APK, desktop plugin, signed update package, standalone manifest and checksums are listed on GitHub.

The release tag identifies the software baseline; subsequent documentation-only commits on main do not imply a new software version.

## Implemented capabilities

| Area | Coverage |
| --- | --- |
| Android gallery and viewer | Adjustable masonry, organizing/drag, multi-selection, temporary galleries, media wall, fullscreen, swipe, pinch and Fit/Fill. |
| Media | Images, GIFs, videos, configurable playback and bounded previews. Experimental GIF frame controls have decoder-dependent limits. |
| Library access | Paired-only LAN access, per-library settings, device management and incremental offline media sync. |
| Editing | Explicitly authorized metadata edits; durable offline journal, automatic/manual sync, conflict review, bulk tag assignment and additive/replacement tag paste. |
| Search & organization | Live text search including IME composition, case-insensitive tag filters, favorite saved-search profiles, recent tag suggestions, direct-tab Tag Manager, visual group editor, bounded merge/split and tag-assignment removal previews, dedicated Folder Manager, live nested folder refresh, and Home navigation. |
| Updates | Independent stable/beta checks, signed packages, guided manual desktop exit/restart, backup and recovery, Android system installer and paired-PC fallback. |

v0.8.8 refines the organization UI and replaces the incomplete Trash enumeration with a paged, read-only compatibility reader for authorized Eagle item metadata. Move to Trash remains a native authorized API operation. Restore/permanent deletion remain desktop actions. The new global tag-removal preview removes exact assignments from matching active media, not tag definitions. Remove Download retains the desktop item and existing per-item sync exclusion. See [CHANGELOG](../CHANGELOG.md) for released changes and constraints.


## Verification

- Linux, Node.js 24.24.0: `node --test --test-reporter=spec --test-concurrency=2 test/*.test.cjs test/*.test.mjs viewer/test/*.test.mjs` in `plugins/mobile-connect` — 121/121 tests, using synthetic data. Shared viewer asset synchronization: 18/18 match (`python scripts/sync_viewer_assets.py --check`).
- Linux, Temurin JDK 17.0.17: all eight host Java test suites compiled and passed with assertions enabled, using SDK 35 stubs, real JSON and ZXing dependencies; host tests do not exercise platform APIs.
- Gradle 8.9, AGP 8.7.3, SDK 35: `gradle --no-daemon :app:assembleDebug :app:assembleRelease` succeeded. The release manifest and Gradle versions agree (0.8.8/808).
- APK aligned and verified with Android Build Tools 35; original signing certificate matched the published v0.8.7 APK and the existing desktop update public key. Package ID and plugin ID unchanged. Signed manifest and package verified with both v0.8.7 and v0.8.8 desktop updaters; native manifest verification, upgrade staging and tamper/downgrade checks passed.
- Maintainer testing of v0.8.7 confirmed nested folders, media assignment, desktop Move to Trash, and Remove Download with auto-sync; the Trash view still showed zero items and the Tag Manager action bar clipped on Android.
- v0.8.8's host tests simulate active-only Eagle enumeration, desktop-originated trash/restoration/removal, blocked protected scopes, unsafe paths and stale tag removal previews. The attempted Chromium viewport check could not launch because the environment's Chromium executable is missing. Real Android/WebView layout, Windows/Eagle metadata compatibility, installed update retention and guided exit/recovery still need physical-device acceptance.
- The prior v0.8.5 release records 104 JavaScript tests, seven Java test suites, mobile Chromium regression checks, package signatures and upgrade staging passing. A later default-concurrency handover run had one temporary-gallery timeout; retry at concurrency 2 passed. The timeout's root cause remains open.

## Next focus

**v0.8.8 physical-device acceptance of Tag Manager layout, Trash, and upgrade from v0.8.7.** The next planned feature release is v0.9.0 (Multi-Library Support & Mobile Media Import). Continue the [open device checks](KNOWN_ISSUES.md) as the [roadmap](ROADMAP.md) evolves.

Use the live [issues](https://github.com/Tintos-ui/WingShelf/issues) and [pull requests](https://github.com/Tintos-ui/WingShelf/pulls) for tracked work rather than hard-coding changing counts in this file.
