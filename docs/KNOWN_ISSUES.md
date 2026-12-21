# Known issues and acceptance

See [project status](PROJECT_STATUS.md) for release and verification evidence. Open checks are not necessarily confirmed defects. Report reproducible public-safe findings in [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues) with versions, environment and expected/actual behavior.

## Observed issues and pending validation

| Area | Evidence | Next check |
| --- | --- | --- |
| Tag matching in v0.8.5 | Reproduced on synthetic data. Case-insensitive filter/assignment fixes pass shared tests on the v0.8.6 branch. | Verify actual live and offline Android behavior before releasing the new build. |
| v0.8.6 candidate build | 115/115 Node tests and 18/18 shared assets verified. Android JDK/Gradle/SDK and signing pipeline unavailable in the development environment. | Compile, run Java suites, verify signed artifacts and check real Eagle operations with disposable data. |
| Windows updater | Earlier upgrade path could leave Eagle running; revised normal-exit/tray fallback implemented in v0.8.5. | Test the revised updater when a newer approved signed candidate exists. The upgrade from v0.8.4 still uses that version's installer and may need a manual quit. |
| Temporary gallery test | A handover default-concurrency run timed out in `viewer/test/v041-ui.test.mjs`; the full retry at concurrency 2 passed. | Reproduce and isolate the failure; capture elapsed time, loaded IDs and selection state. Do not merely increase the test timeout. Android impact is unknown. |
| Large libraries | Representative performance baseline not yet recorded. | Measure first gallery page, filter response, tag catalog refresh, peak preview memory and metadata sync duration. Record library size, device and configuration. |

## Physical-device acceptance

Record Android, WebView, Windows, Eagle and both WingShelf versions. Use disposable fixtures for tests that write metadata; do not share real library content.

| Scenario | Expected verification |
| --- | --- |
| Upgrades and LAN loss | Installed identity, pairing, offline files, preferences, search profiles and pending edits survive compatible upgrades. Offline browsing remains available. Revoked devices lose live access. |
| Navigation and search | Drawer destinations, filters, sorting, saved searches and favorites work across equivalent live and downloaded subsets, restart and Back. |
| Tag groups, merge and split | Verify dedicated manager views, group edits, exact unique counts, explicitly selected destination, stale previews, partial completion, splits and new assignments in Eagle after merge. |
| Folders and paste | Test creation of top-level and nested folders, rename/description, collapse/expand, explicit parent, protected scope, copy and additive/replacement paste on one/many media, offline conflict handling and sync. |
| Editing and sync | Default read-only, explicit authorization, offline journal persistence, manual/automatic reconnect, same-field conflicts, independent edits, resolution, bulk tagging and idempotent retry. |
| Media and layout | Category-specific settings resets, keyboard and rotation, focus, swipe/zoom, GIF fallback and frame controls, paused video frames, preview limits, media wall. |
| Update manager | Normal exit, tray fallback/cancellation, full process exit, backup, relaunch, loaded plugin version and retained pairing. Follow [update checks](UPDATES.md). |

## Known design limits

- Global tag operations are sequential, not transactional. A partial failure may leave earlier operations applied; refresh and inspect before retrying. A split can stop after a bounded processing interval and be previewed again. Older merges have no record, and a split does not restore original per-item history. File access is never used as a fallback for unsupported Eagle API mutations. Folder structure changes and global merge/split are disabled when protected folders are present.
- Item edits use optimistic conflict detection; they are not transactional compare-and-swap operations. See [metadata sync](METADATA-SYNC.md).
- Metadata-only sync does not reconcile media membership or remove missing media files; run media sync for that. Automatic sync is foreground-only. Offline search covers locally available items.
- Saved search profiles are device/library-local, not Eagle Smart Folders.
- Video poster extraction depends on codecs and bounded byte ranges. Manual playback may be needed. Exact GIF frame control depends on the experimental engine.
- Local HTTP is not TLS-encrypted. See [security guidance](../SECURITY.md). Production access requires pairing.

## Development infrastructure

- There is no committed GitHub Actions workflow or Gradle wrapper in the reviewed baseline. Reproducible CI and build-tool setup are proposed improvements, not completed tasks.
- The shared viewer entry point and Android MainActivity are substantial modules. Prefer incremental modularization when related changes warrant it, rather than a speculative rewrite.
