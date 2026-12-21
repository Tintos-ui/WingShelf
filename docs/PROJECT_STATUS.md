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

## Verification

- The v0.8.5 release records 104 JavaScript tests, seven Java test suites, mobile Chromium regression checks, package signatures and upgrade staging passing.
- A subsequent handover run on Node 24.24.0/Linux passed 103/104 tests at default concurrency; a full rerun at concurrency 2 passed 104/104. The reviewed checkout matched sampled GitHub files; full checkout identity was not established.
- The 18 bundled Android viewer assets matched their canonical GitHub sources by blob ID.
- No new executable, device, signature or artifact-content verification was performed during this documentation consolidation. Physical Android and Windows/Eagle acceptance of v0.8.5 remains open.

The documented evidence does not establish that the timeout is resolved or the revised updater works on every Windows installation.

## Next focus

**v0.8.6 planning and v0.8.5 acceptance.** [Issue #2](https://github.com/Tintos-ui/WingShelf/issues/2) tracks the working list for live search, tags and folders. v0.8.5 remains the published baseline. Continue the [open device checks](KNOWN_ISSUES.md) as the [roadmap](ROADMAP.md) evolves.

Use the live [issues](https://github.com/Tintos-ui/WingShelf/issues) and [pull requests](https://github.com/Tintos-ui/WingShelf/pulls) for tracked work rather than hard-coding changing counts in this file.
