# WingShelf project status

Reviewed: **2026-12-21** · Released source: [`v0.8.5`](https://github.com/Tintos-ui/WingShelf/tree/v0.8.5) ([`6fed34e`](https://github.com/Tintos-ui/WingShelf/commit/6fed34ee38ac1ee8c77658745b089f119f44702f)).

## Stable baseline

| Component | Stable version |
| --- | --- |
| Android app | 0.8.5 (versionCode 805) |
| WingShelf Connect | 0.8.5 |

[Navigation & Organization](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.5) is a published stable release. Its APK, desktop plugin, update package, standalone manifest and checksums are listed on GitHub.

The release tag identifies the software baseline; subsequent documentation-only commits on main do not imply a new software version.

## Implemented capabilities

| Area | Coverage |
| --- | --- |
| Android gallery and viewer | Adjustable masonry, organizing/drag, multi-selection, temporary galleries, media wall, fullscreen, swipe, pinch and Fit/Fill. |
| Media | Images, GIFs, videos, configurable playback and bounded previews. Experimental GIF frame controls have decoder-dependent limits. |
| Library access | Paired-only LAN access, per-library settings, device management and incremental offline media sync. |
| Editing | Explicitly authorized metadata edits; durable offline journal, automatic/manual sync, conflict review and bulk tag assignment. |
| Search & organization | Live/offline compound filters, saved profiles, favorites, native Tag Folders, tag management and confirmed multi-tag merging. |
| Updates | Independent stable/beta checks, signed packages, desktop backup and recovery, Android system installer and paired-PC fallback. |

v0.8.5 adds dedicated navigation, unified search/filter/sort, reorganized tag management and settings, and revised desktop updater exit handling. See [CHANGELOG](../CHANGELOG.md) for full released changes.

## Development branch — v0.8.6

[Draft PR #5](https://github.com/Tintos-ui/WingShelf/pull/5) implements the approved [organization scope](https://github.com/Tintos-ui/WingShelf/issues/2). See the Unreleased section of the [changelog](../CHANGELOG.md). The working source targets version 0.8.6 (Android code 806); main and published signed artifacts remain v0.8.5.

- Automated Node.js 26.15.1/Windows: 115/115 tests passed at concurrency 2, using synthetic data, including merge persistence, split preview and replacement, folder operations, tag manager and live search. Android asset sync: 18/18 match.
- Native Java paste/replace and organization changes were edited and unit assertions added; not compiled or executed here. The Android SDK, JDK and Gradle toolchain were unavailable. Real Eagle APIs and installed Android behavior must be checked with disposable library data. No new APK, plugin release, signed update package, or manifest has been published.
- Release gates: build/test native components, assemble signed artifacts with existing identities, verify version/checksums/manifests, then publish. Physical device acceptance stays separately tracked.

## Verification

- The v0.8.5 release records 104 JavaScript tests, seven Java test suites, mobile Chromium regression checks, package signatures and upgrade staging passing.
- A subsequent handover run on Node 24.24.0/Linux passed 103/104 tests at default concurrency; a full rerun at concurrency 2 passed 104/104. The reviewed checkout matched sampled GitHub files; full checkout identity was not established.
- The 18 bundled Android viewer assets matched their canonical GitHub sources by blob ID.
- No new executable, device, signature or artifact-content verification was performed during this documentation consolidation. Physical Android and Windows/Eagle acceptance of v0.8.5 remains open.

The documented evidence does not establish that the timeout is resolved or the revised updater works on every Windows installation.

## Next focus

**v0.8.6 build and release verification; v0.8.5 acceptance.** [Issue #2](https://github.com/Tintos-ui/WingShelf/issues/2) tracks the working list for live search, tags and folders. v0.8.5 remains the published baseline. Continue the [open device checks](KNOWN_ISSUES.md) as the [roadmap](ROADMAP.md) evolves.

Use the live [issues](https://github.com/Tintos-ui/WingShelf/issues) and [pull requests](https://github.com/Tintos-ui/WingShelf/pulls) for tracked work rather than hard-coding changing counts in this file.
