# Known issues and acceptance

See [project status](PROJECT_STATUS.md) for release and verification evidence. Open checks are not necessarily confirmed defects. Report reproducible public-safe findings in [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues) with versions, environment and expected/actual behavior.

## Current Beta and Web Capture

[0.10.21](PROJECT_STATUS.md#v01021-beta) still needs [physical acceptance](BETA_WORKFLOWS.md). A Firefox Android test with Capture 0.10.5 showed a hard-to-identify list and missed an Instagram video. The 0.10.6 grid and picker were tested with synthetic pages. A detected player or a visible poster cannot establish that a complete public video file exists. Real browser handoff and a permitted end-to-end import remain open.

## v0.10.5 checks

Use one cumulative device session after publication. Prior results below apply only to their original version.

- Compare audio focus and interruptions, headphone disconnects, track availability and swipe continuity. Review video zoom, seeking, trimmed audio timing, animated exports and image orientation with disposable originals.
- Check switching, Back from both library entry points, keyboard paste, Android touch feedback settings and the explicit app chooser for visual search. Inspect import and batch previews in a disposable library before applying changes.
- Firefox Android requires separate signed-extension installation and a real handoff. Direct files, page metadata, signed-in pages and split streams have different limitations. No service-specific compatibility claim is made. [Real Eagle checks](https://github.com/Tintos-ui/WingShelf/issues/15) remain separate.

## v0.10.4 device acceptance

### Observed on the phone

On a Galaxy A56 5G (SM-A566B, Android 17, API 37, 120 Hz), the unified library workflows worked and a previously Eagle-synced library remained usable. Previews and ordinary video and GIF playback improved substantially in the reported session. Earlier file-specific preview and playback failures did not recur on the items tried. This observation does not establish compatibility with all files or validate a new Eagle import.

GIF creation and saving worked in the tested case. Import worked for images and GIFs copied from a browser and for URL capture. Focus mode, GIF pinch zoom, double tap and hiding controls worked in the exercised paths. These observations leave offline operation and real Eagle import and synchronization unverified.

### Interaction follow-up

- Reproduced on the reference phone by the tester: open the library selection screen and press Android Back. The app exits instead of returning to the previous screen. Recheck the entry route and active library with disposable data and distinguish an exit from a crash.
- Haptic feedback was not perceptible. Check device vibration preferences, app settings and a known system interaction before attributing this to the app or platform.
- See [design follow-up](ROADMAP.md#feedback-after-v0104) for editing friction and navigation requests.

### Built-in diagnostics

**Settings → Playback → Media diagnostics** played all four muted 320 × 180 clips at 24 fps. Each rendered 36 frames with zero dropped or skipped. Thermal status stayed at none. Java heap increased by 6 MiB and native heap by 1 MiB during this run.

| Clip | Decoder | First frame |
| --- | --- | ---: |
| H.264 | Hardware | 235 ms |
| HEVC | Hardware | 180 ms |
| VP9 | Hardware | 185 ms |
| AV1 | Software | 135 ms |

The [GIF test](../apps/mobile-viewer/app/src/main/java/de/eaglemobile/viewer/MediaDiagnostics.java#L215-L239) measured 1,360 ms between Android start and end callbacks with repeats disabled. The [fixture](../apps/mobile-viewer/app/src/main/assets/diagnostics/pulse.gif) encodes seven pairs of 80 and 120 ms plus a final 100 ms frame. That totals 1,500 ms. Ending at the onset of the last frame would predict 1,400 ms, leaving 40 ms unexplained. Callback scheduling could affect the interval. A single callback reading cannot establish visible playback speed.

For a reproducible timing check, repeat cold and warm runs at fixed refresh rate. Compare callback times with visible frame transitions and successive loop starts using synthetic clips with identical content and different final delays. Record the median and range and compare the diagnostic drawable with ordinary viewer playback. Treat the discrepancy as an investigation point.

### Remaining checks

- Extend coverage of video editing, GIF boundaries and export beyond the single successful case. Compare an affected clip in the detail viewer and feed. Check sound, seeking, app switching and rotation. An emulator cannot establish Samsung hardware performance or audio sync.
- Pause and step through a GIF, scroll through a mixed library, and use **Add media → Paste media** with an image, a GIF and a link from the Samsung keyboard. Some sources provide a still or link only.
- Check **Library Insights → Media health** on the migrated library. For a disposable Eagle source verify the authorized download, a fresh comparison and the old pending queue. Keep [real-host acceptance](https://github.com/Tintos-ui/WingShelf/issues/15) separate.
- A digest calculated at migration identifies the bytes already on the phone. A previously corrupted original might have a valid saved digest. Use **Add media** to keep a different clean original as a separate item. See [recovery limits](MEDIA_HEALTH.md).

## Video playback investigation

In v0.10.3 direct playback can fail after opening an item and pressing Play. The cause on physical devices remains unconfirmed. The [v0.10.3 detail viewer](https://github.com/Tintos-ui/WingShelf/blob/v0.10.3/plugins/mobile-connect/viewer/public/app.js) suggests a codec problem for every video error and discards the player. A missing preview alone does not establish that the original is damaged.

Local diagnostics used the synthetic two-second MP4 in [Virtual Eagle](../plugins/mobile-connect/viewer/test/virtual-eagle.mjs) and Chromium 131 with a simulated Android bridge.

- In v0.9.4 and v0.10.3 a temporary HTTP 503 on the media request produced the codec hint. The intact video played with the request restored. A failed gallery preview stayed inactive across foreground and status refresh until the tile was recreated.
- In v0.10.3 a 4,096-byte prefix of the 53,848-byte MP4 started and then failed to decode. An HEVC variant unsupported by the test browser failed before playback. Both displayed the same hint. H.264 samples with the index at either end and a fragmented MP4 started successfully.
- A separate JVM exercise confirmed the on-device importer accepted the truncated file. Format recognition alone cannot verify playback. The paired Eagle download follows a different path. No corruption during Eagle transfer has been demonstrated.

The [v0.10.4 player](VIDEO_TOOLS.md#playback-in-v0104) reports separate failure categories. See the [partial phone observations](#observed-on-the-phone) above.

## v0.10.3 Beta checks

The [release run](https://github.com/Tintos-ui/WingShelf/actions/runs/52798588955) passed 292 automated checks. All eight API 35 renderer exits followed a logged WebView destruction. Two occurred during deliberate recreation or library switching and six during final teardown. No active renderer loss was observed. On API 34 the Trash detail capture caught the grid transition, so check that preview on a phone. The original, Back navigation and restoration passed their functional checks.

Use disposable media for the first [manual link](LIBRARY_LINKS.md). Keeping the correct desktop library open throughout a transfer remains necessary pending [real-host verification](https://github.com/Tintos-ui/WingShelf/issues/15). Check storage availability for temporary comparisons, Android provider access, supported browser handoff, phone-specific video decoding and ZIP restore. The extension is supplied as source. Live login-only pages and script-generated sources may require sharing the original file.

### On-phone acceptance for v0.10.3

1. In airplane mode create two libraries. Import a photo, GIF and clip in the first. Reopen it and confirm the second is empty. Export and restore a ZIP into a separate library.
2. In Media Feed let the controls fade, swipe to the next item and tap to reveal them. Pause a GIF, rotate, return to the gallery and choose **Continue feed**.
3. In Library Insights open **Without tags**, save a dynamic collection and select two items. Add a folder and tag both. Confirm the collection updates, the folder retains them and the other library stays unchanged. Check a Trash preview and restore one item.
4. Share a public HTTPS page from the browser and verify the source, preview and destination before saving. Create a frame and a short GIF from a portrait video and play both in another viewer.
5. For optional Eagle testing, compare a disposable folder, send one item each way and deliberately change a title on both sides. Resolve the conflict and compare again to check for duplicates. Leave the desktop library open throughout.

## v0.9.4 cumulative Beta

- The [release run](https://github.com/Tintos-ui/WingShelf/actions/runs/52628518702) passed 267 automated checks on [`aaecb994c`](https://github.com/Tintos-ui/WingShelf/commit/aaecb994cca9b6ced3bf60123e61d52cfcc4412d). API 35 logged 4 WebView renderer exits during teardown after the tested interactions finished. Real Windows import and physical phone checks remain open.
- An [earlier Android 15 capture](https://github.com/Tintos-ui/WingShelf/actions/runs/52613320581) showed the offline Feed header before the image was visible. Device tests and the independent audit now check for the rendered offline photo in the screenshot.

- [Media Feed](MEDIA_FEED.md) uses WebView codecs and device playback policies. Test sustained scrolling, orientation changes, audio focus, high-bitrate clips and battery use on a phone. Playback can require an explicit tap. A missing original should remain skippable.
- Media import is experimental. Real Eagle transfers on Windows still need testing. Keep the destination library open on the PC until the transfer finishes. If the outcome is unclear, check both libraries and use Check status before any retry. See [#15](https://github.com/Tintos-ui/WingShelf/issues/15). Automatic sync never dispatches imports.

### v0.9.3 scope included in v0.9.4

- The [first run](https://github.com/Tintos-ui/WingShelf/actions/runs/51207210349) on API 34 stopped when Android killed the instrumentation process because the Google Play services font provider died. The emulator now gets a bounded startup window before any installations. This does not retry failed steps. It does not establish the cause of earlier unexplained process exits.
- On API 35 the same run verified DOM content but captured the offline overview and history before the WebView presented the expected frames. The test now waits for a submitted frame and checks the downloaded preview pixels.
- That run also reported a 24% higher median peak Node RSS (162.59 vs 131.13 MiB, three samples each). Five additional comparisons on a separate Linux host with Node 24.24.0 gave pooled medians of 131.23 vs 140.61 MiB (15 processes each). Timing varied across runs. Twenty offline analysis passes over 20,000 items retained 14.76–14.88 MiB of JS heap after collection. These are host observations, not Android memory limits.

- [Library Insights](LIBRARY_INSIGHTS.md) separates the live catalog from the downloaded subset and shows up to 20 recent mobile import receipts. Storage overview is app-wide. Test large real folder trees, unusual tag names and disconnected pairings on a phone.

### v0.9.2 scope included in v0.9.4

- The [inspector](METADATA_INSPECTOR.md) requires a downloaded or staged original. Embedded fields vary by format. It excludes GPS, does not cover every vendor-specific container and may report partial data at its parsing limits. Check long fields, accessibility, camera photos and phone videos on a physical device.

### v0.9.1 scope included in v0.9.4

- The [manual Sync run](https://github.com/Tintos-ui/WingShelf/actions/runs/51203555166) passed 244 checks. A slower Android 15 run exposed an unintended tap on long press. Holds now check touch duration before accepting a tap. Previously, two API 34 instrumentation processes exited at the transition from a declined import to the gallery without a captured Java crash. The test now compares the same live gallery across Share, checks its rendered frame before navigating, and verifies Back input and the resulting destination separately. The original process exits remain unexplained. In the successful run, all five Android 15 renderer exits occurred during teardown after completed interactions.

- [Native import](MOBILE_IMPORT.md) is opt-in. Real Eagle acceptance is pending. A switch on the PC during an asynchronous write may leave the result uncertain. The phone stops the batch and requires verification. Keep the target open until completion. Remote duplicate lookup is unavailable.
- The system picker result can be simulated in instrumentation. OEM picker UI and grants from real external providers still require physical acceptance.
- The [first import run](https://github.com/Tintos-ui/WingShelf/actions/runs/51167968665) remained on the review form after dismissing the confirmation on API 34. API 35 completed the transfer but rejected test cleanup through a MediaStore URI. The test now verifies input focus before leaving the form and removes only newly created test files from the app's own media directory. The [corrected run](https://github.com/Tintos-ui/WingShelf/actions/runs/51169956976) passed on both profiles. [Real Eagle transfers](https://github.com/Tintos-ui/WingShelf/issues/15) remain unverified.

## v0.9.0 Beta

[Release run](https://github.com/Tintos-ui/WingShelf/actions/runs/51163280501) on [`1964339f1`](https://github.com/Tintos-ui/WingShelf/commit/1964339f12a33cc3c0cd93734444704aac0064c6) passed the full audit, including both emulator profiles with overlapping item IDs. API 35 recorded two renderer exits after the test marked completed interactions and started activity teardown. No foreground renderer failure or WingShelf ANR was recorded. Monitor on physical devices.

- A [post-release documentation run](https://github.com/Tintos-ui/WingShelf/actions/runs/51165858025/attempts/1) of the v0.9.0 source reported a process exit in the API 34 offline Trash scenario with no Java exception in the captured app log. The [device retry](https://github.com/Tintos-ui/WingShelf/actions/runs/51165858025/attempts/2) passed but its audit downloaded the original failed device artifact. A [fresh full run](https://github.com/Tintos-ui/WingShelf/actions/runs/51168930635) passed all 223 checks. The exit did not recur. Its cause is still unknown.
- Switching is blocked during a sync or write. Pause a long sync in Sync, wait for the operation to finish, then choose the other library. Unselected libraries show local availability and are checked for live access only after selection.
- Disconnect retains an offline record. A new pairing has its own identity and cannot silently take ownership of retained changes. See [Manage libraries](MULTI_LIBRARY.md).
- Physical checks remain for an in-place signed upgrade, scanning two QR codes, changing the active library on one real Eagle desktop, protected folders, a revoked connection and interrupted LAN access.

## Observed issues and pending validation

| Area | Evidence | Next check |
| --- | --- | --- |
| Android live typing | v0.8.6 required IME Search during composition; v0.8.7 processes composing input and debounces. | Verify real keyboard insertion, deletion, suggestions, search and Back. |
| Nested folder catalog | v0.8.6 could create a folder in Eagle without displaying it on Android, even after refresh. v0.8.7 prefers the live folder list, retains protected scope and rechecks writes. | Maintainer confirmed nested folders and assignment in v0.8.7; continue regression checks. |
| Windows updater | Automatic restart from v0.8.6 was unreliable. v0.8.7 uses a guided manual exit and restart. | The v0.8.6 → v0.8.7 transition still uses the older installer; quit and reopen Eagle manually if necessary. Check the next upgrade with the revised installer. |
| Trash | v0.8.8 device feedback: deleted entries are visible but thumbnails are missing. See [#9](https://github.com/Tintos-ui/WingShelf/issues/9). v0.8.9 preview/playback remained unreliable in real Eagle. v0.8.10 replaces the mobile view with independent local Trash; both emulator scenarios passed. | Verify online-only JPG, GIF and MP4, previews and playback, connected Eagle move confirmation, local restore and permanent deletion, offline-only move and reconnect exclusions in a disposable real library. Eagle-originated entries are not imported; desktop restore/delete are separate. No auto-purge. |
| Download exclusions | Per-item exclusions persist; v0.8.11 allows reviewing media, folder and permanent-deletion rules. Both emulators verified names/previews and allowing only one media rule. | Check folder and deleted rules and offline ID fallback on physical Android. |
| Tag Manager viewport | v0.8.7 action footer was cut off on a physical Android device; maintainer reports the v0.8.8 All Tags/Groups/Ungrouped, group creation and merge/history UI are substantially improved. | Test portrait/landscape, open keyboard, long tags, large fonts and every action and Save button. Host DOM, browser and emulator tests pass; physical devices still need checking. |
| Temporary gallery test | A handover default-concurrency run timed out in `viewer/test/v041-ui.test.mjs`; the full retry at concurrency 2 passed. | Reproduce and isolate the failure; capture elapsed time, loaded IDs and selection state. Do not merely increase the test timeout. Android impact is unknown. |
| Large libraries | Representative performance baseline not yet recorded. | Measure first gallery page, filter response, tag catalog refresh, peak preview memory and metadata sync duration. Record library size, device and configuration. |

### Connected restore (v0.8.10)

Maintainer confirmed the restored original is present in the native offline library but not in connected All Media. v0.8.11 addresses this using an explicit local-only overlay, without attempting unsupported desktop restoration. Both emulator profiles passed connected move/restore and management screens; verify physical device again after publication. Offline or no longer active excluded media use their identifiers; connected authorized entries resolve names and thumbnails. Storage figures count app file lengths and shared links once, excluding installed APK and filesystem overhead.

## Physical-device acceptance

Record Android, WebView, Windows, Eagle and both WingShelf versions. Use disposable fixtures for tests that write metadata; do not share real library content.

| Scenario | Expected verification |
| --- | --- |
| Upgrades and LAN loss | Installed identity, pairing, offline files, preferences, search profiles and pending edits survive compatible upgrades. Offline browsing remains available. Revoked devices lose live access. |
| Navigation and search | Drawer destinations, filters, sorting, saved searches and saved-search favorites work across equivalent live and downloaded subsets, restart and Back. |
| Tag groups, merge and split | Verify direct tabs, selectable rows, visual colors, group edits, exact unique counts, selected destination, stale merge/removal previews, partial completion, splits and assignments in Eagle. |
| Folders and paste | Test creation of top-level and nested folders, rename/description, collapse/expand, explicit parent, protected scope, copy and additive/replacement paste on one/many media, offline conflict handling and sync. |
| Trash | Use disposable JPG/GIF/MP4: confirm local previews and playback, connected Eagle move, Restore in connected All Media and offline, Local badge and no duplicate after desktop restore, search/sort/type/long-press/detail restore, local-only offline move and independent permanent delete/empty. |
| Download exclusions and storage | Verify individual media/folder/deleted rules, online names/previews and offline ID fallback, auto-sync selection, storage categories and preview clearing without deleting originals or updates. |
| Editing and sync | Default read-only, explicit authorization, offline journal persistence, manual/automatic reconnect, same-field conflicts, independent edits, resolution, bulk tagging and idempotent retry. |
| Media and layout | Category-specific settings resets, keyboard and rotation, focus, swipe/zoom, GIF fallback and frame controls, paused video frames, preview limits, media wall. |
| Update manager | Manual tray Quit, cancellation, full process exit, backup, manual reopen, loaded plugin version and retained pairing. Follow [update checks](UPDATES.md). |

## Known design limits

- Global tag operations are sequential, not transactional. A partial failure may leave earlier operations applied; refresh and inspect before retrying. A split can stop after a bounded processing interval and be previewed again. Older merges have no record, and a split does not restore original per-item history. File access is never used as a fallback for unsupported Eagle API mutations. Folder structure changes and global merge/split are disabled when protected folders are present.
- Item edits use optimistic conflict detection; they are not transactional compare-and-swap operations. See [metadata sync](METADATA-SYNC.md).
- Metadata-only sync does not reconcile media membership or remove missing media files; run media sync for that. Automatic sync is foreground-only. Offline search covers locally available items.
- Saved search profiles are device/library-local, not Eagle Smart Folders.
- Video poster extraction depends on codecs and bounded byte ranges. Manual playback may be needed. Exact GIF frame control depends on the experimental engine.
- Local HTTP is not TLS-encrypted. See [security guidance](../SECURITY.md). Production access requires pairing.

## Development infrastructure

- [Test Lab](TEST_LAB.md) uses synthetic media, Chrome, two Android emulators and host performance measurements. Real Eagle paths and permissions, device codecs, touch, hardware performance, Windows installation and production-signed upgrade acceptance remain separate. Keep [#9](https://github.com/Tintos-ui/WingShelf/issues/9) open until verified with actual Eagle.
- Android API 35 logged renderer exits after completed interactions entered teardown in the [v0.8.11 release run](https://github.com/Tintos-ui/WingShelf/actions/runs/50942991739), as in v0.8.10. All device interaction scenarios and the evidence audit passed. Watch for unexpected exits in real usage. Host sync-planning median increased 1.13 ms (21.6%) in the final run with identical application artifacts; previous run measured a 0.8% decrease. Monitor repeatability; physical performance remains unverified.
- The shared viewer entry point and Android MainActivity are substantial modules. Prefer incremental modularization when related changes warrant it, rather than a speculative rewrite.


### v0.8.9 refinement — device acceptance
- Verify search focus suggestions, explicit Enter/blur history, disabling/clearing history, saved-search pin/rename and combined advanced filters online and offline.
- Verify compact selection actions and overflow, long-press behavior, drag ordering, folder manager hierarchy, local colors/icons/pins after restart and offline switching, sidebar ordering/visibility and startup choices.
- Verify portrait/landscape columns, two-result layout, toolbar reveal on upward scroll, Media Wall title toggle, haptics and keep-awake in the Android viewer. Native haptics honor the Android system preference and WebView gesture gate.
- No unsupported Eagle Trash restore/permanent-delete writes, and no inferred deletion status for unreadable metadata. Further disposable-library acceptance is required for actual Eagle Trash previews and all readable entries.
