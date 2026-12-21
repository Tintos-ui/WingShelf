# WingShelf project status

Reviewed: **2026-12-21** · Released source: [`v0.8.6`](https://github.com/Tintos-ui/WingShelf/tree/v0.8.6).

## Stable baseline

| Component | Stable version |
| --- | --- |
| Android app | 0.8.6 (versionCode 806) |
| WingShelf Connect | 0.8.6 |

[Tag Management & Live Search](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.6) is the stable release. Its APK, desktop plugin, signed update package, standalone manifest and checksums are listed on GitHub.

The release tag identifies the software baseline; subsequent documentation-only commits on main do not imply a new software version.

## Implemented capabilities

| Area | Coverage |
| --- | --- |
| Android gallery and viewer | Adjustable masonry, organizing/drag, multi-selection, temporary galleries, media wall, fullscreen, swipe, pinch and Fit/Fill. |
| Media | Images, GIFs, videos, configurable playback and bounded previews. Experimental GIF frame controls have decoder-dependent limits. |
| Library access | Paired-only LAN access, per-library settings, device management and incremental offline media sync. |
| Editing | Explicitly authorized metadata edits; durable offline journal, automatic/manual sync, conflict review, bulk tag assignment and additive/replacement tag paste. |
| Search & organization | Live text search, case-insensitive tag filters, saved profiles, favorites, dedicated native tag/group management, bounded merge/split workflows, and media-folder creation/editing. |
| Updates | Independent stable/beta checks, signed packages, desktop backup and recovery, Android system installer and paired-PC fallback. |

v0.8.6 implements the [approved organization scope](https://github.com/Tintos-ui/WingShelf/issues/2) in [PR #5](https://github.com/Tintos-ui/WingShelf/pull/5). See [CHANGELOG](../CHANGELOG.md) for released changes and constraints.

## Verification

- Linux, Node.js 24.24.0: `node --test --test-reporter=spec --test-concurrency=2 test/*.test.cjs test/*.test.mjs viewer/test/*.test.mjs` in `plugins/mobile-connect` — 115/115 tests, using synthetic data. Shared viewer asset synchronization: 18/18 match (`python scripts/sync_viewer_assets.py --check`).
- Linux, Temurin JDK 17.0.17: all eight host Java test suites compiled and passed with assertions enabled, using SDK 35 stubs, real JSON and ZXing dependencies; host tests do not exercise platform APIs.
- Gradle 8.9, AGP 8.7.3, SDK 35: `gradle --no-daemon :app:assembleDebug :app:assembleRelease` succeeded. The release manifest and Gradle versions agree (0.8.6/806).
- APK aligned and verified with Android Build Tools 35; original signing certificate matched the published v0.8.5 APK and the existing desktop update public key. Package ID and plugin ID unchanged. Signed manifest and package verified with both v0.8.5 and v0.8.6 desktop updaters; native manifest verification, upgrade staging and tamper/downgrade checks passed.
- Physical Android, WebView and Windows/Eagle acceptance has not been performed in this environment. Actual upgrade retention, installed native UI, real Eagle organization writes and updater restart/recovery require a device and disposable test library.
- The prior v0.8.5 release records 104 JavaScript tests, seven Java test suites, mobile Chromium regression checks, package signatures and upgrade staging passing. A later default-concurrency handover run had one temporary-gallery timeout; retry at concurrency 2 passed. The timeout's root cause remains open.

## Next focus

**v0.8.6 physical-device acceptance and upgrade from v0.8.5.** Continue the [open device checks](KNOWN_ISSUES.md) as the [roadmap](ROADMAP.md) evolves.

Use the live [issues](https://github.com/Tintos-ui/WingShelf/issues) and [pull requests](https://github.com/Tintos-ui/WingShelf/pulls) for tracked work rather than hard-coding changing counts in this file.
