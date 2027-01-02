# Changelog

## v0.10.54 · Development

The on-device library offers a local Auto Tagger sample preview. Regular builds cannot send these samples for inference. The USB development fixture uses synthetic responses. No Windows pairing or semantic search is included.

Edit pasted video links with the system keyboard. Review the size before downloading a fixed-length MP4 larger than 128 MiB. Choose extended review for finite HLS or DASH up to 30 minutes, 384 segments and 240 MiB of input. Long MP4 trims use keyframes and available storage. Bounce GIF export can reuse encoded frames. Removing a local folder retains media and supports immediate undo. Quick actions distinguish the last action from saved templates.

## v0.10.53 · Candidate

People & Characters supports moving links, splitting a selection into a new label and reviewing a merge with aliases and saved combinations. Undo is available before closing or making another change. Downloaded Eagle items support device-only labels in the offline view. No Eagle metadata is changed.

Web video downloader accepts short static DASH VOD with one clear AVC video and one AAC audio track. Review the result before saving an MP4. Protected players, live streams, byte ranges and audio-only files are unsupported. See [limits and tests](docs/WEB_CAPTURE.md). Mobile Browser Extension source labels manifest links. An installed older extension does not acquire these changes with the APK.

On Android 10 and later, Local AI offers an experimental, single-session USB connection and model load check. It requires a separately isolated Linux runner. The release check cannot send prompts or media. Auto Tagger for phone files is debug-only. Existing paired PC library controls retain their local-only requirements.

## v0.10.52 · Development

Save an ordered temporary gallery as a separate device feed. Resume it without moving the ordinary Continue position. Open a working copy to reorder items. Compare & pick appears in duplicate and similarity reviews. For supported separate HLS tracks choose an explicitly labelled audio language before downloading. Language labels come from the source. Check real speech and audio sync separately.

## v0.10.51 · Development

Choose an HLS quality before downloading. Review a single MP4 assembled from compatible separate AVC and AAC tracks. GIF export reuses palette buffers across frames.

## v0.10.47 · Unreleased

Repair an individual playlist entry in place. Replace now keeps the old queue when any selected file lacks lasting access or the selection contains duplicates.

## v0.10.46 · Unreleased

Resume each saved Android feed independently. Choose From start to begin with current results, or clear the position under Edit.

## v0.10.45 · Unreleased

Fill blank descriptions or source links across a selection without replacing existing entries. Append a shared note and review affected items before saving.

## v0.10.44 · Unreleased

Filter recent imports by UTC day and save dynamic 7, 30 or 90 day searches in on-device libraries. Undo a newly saved rule without changing media.

## v0.10.43 · Unreleased

- In a Web Capture batch, **Review skipped** brings earlier skipped links back before the current item. Saved items stay out of the queue. Original links replace unsaved edits. Closing discards all pending links.

## v0.10.42 · Unreleased

- **Web capture** accepts more complete MP4 responses and distinguishes download failures from missing previews. If Firefox offers a permitted download, choose the saved file from the error screen and review its destination. No support for restricted sites or segmented streams is implied.
- **Manage libraries → Export backup → Include labels** now includes saved People & Characters combinations. Review the counts and keep the unencrypted ZIP private. Restore as a new library with 0.10.42 or later. Choosing **Without labels** excludes names from this overlay and its rules. Ordinary metadata may still contain names.

## v0.10.41 · Unreleased

- **Select & manage → More → People & Characters** in an on-device library. Select 2–100 items, choose up to eight existing labels by name or alias, review additions per item and tap **Add links**. Use **Undo last change** before closing to reverse the batch. Existing links, tags, originals and saved combinations stay intact. Create the first label on a single item. No recognition or Eagle writes. Check long names and landscape on hardware.

## v0.10.40 · Unreleased

- **Image tools → Crop** fits a square, 4:5, 5:4, 9:16 or 16:9 window to the oriented working image. Choose a position or refine pixel margins. Full clears the trim. Preview before saving a separate PNG (alpha retained) or exporting JPEG (opaque). Output size limits and pixel rounding still apply. Check small screens and the device picker on hardware.

## v0.10.39 · Unreleased

- Video tools distinguishes an unsaved GIF preview from a saved copy. Stop or discard and retry with the range intact. **Save & open GIF** opens the new on-device item. Downloaded Eagle clips still export to Files.

## v0.10.38 · Unreleased

- JPEG copies now report rendering, preview readiness, destination selection and writing separately. Cancelling Files returns to the editor without writing the copy.

## v0.10.37 · Unreleased

- Android **Image tools → Export JPEG copy…** shows the encoded result and exact byte count before opening Files. Set a long edge and quality. Transparency becomes white. The original and library metadata stay unchanged. PNG remains available for transparency.
- The independent runner scheduling contract is an isolated study. No new AI service is enabled. Physical document-provider checks remain pending.

## v0.10.36 · Unreleased

- In **Media Organization → People & Characters → Combine labels**, save a live combination. Reopen from Saved combinations in the same device library. Changes to links and label names are reflected on next open. Removing a label drops dependent rules. Undo restores them together. Current gallery criteria still apply.
- The isolated Android test runner now supports five-minute peer retention with explicit reconnect, new review and key removal. No PC service or AI model is included in production. Physical acceptance remains pending.

## v0.10.35 · [Public Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.35)

- Apply a gallery search, folder or tag filters first, then open **Media Organization → People & Characters**. Local name, alias and combined results inherit those criteria. Clear them inside the results to widen that view. Return to restore the earlier gallery. Label counts describe the library before filtering.
- Debug builds exercise one-time enrollment with a synthetic invitation and disposable runner. Independent PC setup and real inference remain unavailable. Check filter restoration on a physical phone separately.

## v0.10.34 · Unreleased

- In **Media Organization → People & Characters → Combine labels**, choose two manual labels by name or alias. Open their intersection, union or first label without the second. The counts include only available current revisions outside Trash in this on-device library.
- Android test builds exercise a disposable mutual TLS connection with generated pixels. No independent PC model is available. Production APK verification rejects the lab transport, sample service and experimental tagger.
- On a handset check the filter counts and Back in two local libraries with overlapping labels. Real PC enrollment, local inference and Firefox site support remain separate checks.

## v0.10.33 · [Public Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.33)

Build 935 · [Test Lab](https://github.com/Tintos-ui/WingShelf/actions/runs/53004355083) · 407/407 checks. Includes the unreleased 0.10.32 changes.

- **Viewer & playback → Reduce autoplay** chooses still gallery previews, pauses GIFs and starts videos muted and paused in the viewer. The feed has separate controls. Already playing media may need reopening.
- **Undo** restores the last setting change, preset or tab reset until you switch tabs or close Settings. Clearing search history is permanent. Existing preferences and defaults are unchanged.
- Use **Find** to locate editable library shortcuts under **Quick controls**. Search for “shortcut offline” in a PC library. The jump does not toggle visibility.
- The debug-only Auto Tagger can apply individually reviewed synthetic samples together. Editing removes approval. A stale sample blocks the whole group. Undo restores it in one step.
- On hardware check Back, touch feedback with Android system feedback on and off, and Settings in both orientations with the keyboard open.

## v0.10.32 · Unreleased

- In **Settings → Find**, search visible setting names or categories. Pick a result to focus it without changing it. Try “playback speed”, “portrait columns” or “haptic” on Android.
- The AI status distinguishes offline and disconnected PC libraries. **Libraries** opens the existing switcher. Back keeps the active library and never grants access.
- Open **Local AI** in the gallery menu. Paired PC libraries use the same model and chat dialog as Settings → Privacy. Check the current library and local-only requirements before choosing a model. No background discovery.
- On-device libraries show the active scope and unavailable pairing status. No phone files are sent. Independent PC pairing is unfinished.
- Debug builds only can review generated pixels with an isolated Android service, edit temporary color tags and undo. No model or library write. Test both menu routes and Back on hardware.

## v0.10.31 · [Public Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.31)

- In **Library & backup → Export backup**, choose **Include labels** to save private names, aliases and exact item links in a plain ZIP alongside originals and local Trash. Only choose a trusted destination. Missing or changed links are counted and omitted. **Without labels** preserves format 1 for older readers.
- **Restore backup** always creates a new local library. Check counts and choose whether to include names. A labelled ZIP requires 0.10.31 or newer. Build 932 kept labels on the original device, so older backups cannot recover them. Deleting an app label does not erase earlier ZIPs.
- No automatic transfers, Eagle changes, embeddings or recognition. A checksum catches corruption but does not authenticate the author. Use only trusted archives. Physical check pending for Android document providers, cancellation and reopening both libraries offline.


## v0.10.30 · Build 932

- In a local library, open an item and choose **People & Characters**. Create a name with optional aliases or link several names. Open **Media Organization → People & Characters** to search, edit or browse unassigned items. Undo the last change before closing the sheet.
- Manual links stay on this device and use original file revisions. They are excluded from library transfers and Eagle. No face recognition, automatic naming, model or network. The separate Auto Tagger experiment runs only in debug builds.
- Device check pending. Assign two names, restart offline, find by alias, switch libraries, undo an unlink and check originals and ordinary tags.


WingShelf began as a private, read-only Eagle mobile viewer. Releases before the first public version are documented here for context; their original source snapshots are not part of this repository's history.

## v0.10.29 · [Public Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.29)

- Browse Media Organization separately from storage and coverage.
- Step through animated WebP in compatible viewers. Compare sampled local GIF and WebP frames by explicit selection.

## v0.10.28 · Unreleased

- Adjust GIF start and end separately and preview up to 60 seconds.
- Manage playback and tracks directly in the feed playlist.
- Open library options from the switcher and return with Back.

## v0.10.27 · Unreleased

- Keep the current filter when an unsupported legacy tag is selected.
- Browse tags beyond the first 100 matches. Exact names appear first. Narrow suggestions by group without changing your current results.

## v0.10.26 · Unreleased

- Search within a title, description, tag, source link or exact website. Save local website collections that include new matches.

## v0.10.25 · Beta · 2026-12-31

[Build 927](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.25) includes the changes from v0.10.22 through v0.10.25. [404 automated checks](https://github.com/Tintos-ui/WingShelf/actions/runs/52935290889) passed with synthetic media and a simulated model.

- Review two to four selected PC images in a paired library. Approve previews individually before running local vision suggestions. Cancel or retry unfinished reviews. Copy suggestions manually without automatic metadata writes.

## v0.10.24 · Included in v0.10.25

- Filter missing source links and descriptions together or separately. Save local rules from Filters or Insights. Clear filtered selections after metadata changes to protect hidden items from subsequent edits.

## v0.10.23 · Included in v0.10.25

- Find direct video links on crowded pages, distinguish poster images from video links and return to page choices after a redirect. Known stream manifests and partial transfers are excluded.
- The separate Capture 0.10.6 extension source adds a paged preview grid and temporary on-page selection. Firefox Android handoff and real Instagram compatibility still need testing.

## v0.10.22 · Included in v0.10.25

- Find visually similar images across preview ranges from one on-device reference. Review ranked matches in Compare & pick without modifying originals.

## v0.10.21 · Beta · 2026-12-31

[Offline coverage](docs/LIBRARY_INSIGHTS.md#offline-coverage) compares the authorized live catalog with the phone index. Preview items still missing by type. Select a local report of app build, Android API, scope and counts for troubleshooting.

## v0.10.20 · Unreleased

[Local transfers](docs/LOCAL_LIBRARIES.md#export-an-original) now check the saved digest before opening the export stream and again during copying. Backup checks for changed catalogs before marking completion. Stopping a file import can discard an unfinished copy while keeping completed items.

## v0.10.19 · Unreleased

[Compare and pick](docs/LIBRARY_INSIGHTS.md#compare-and-pick) in an on-device library. Keep one reference fixed, mark preferred variants and narrow a selection of 2–100 items. Restore the previous selection before making another change.

## v0.10.18 · Unreleased

[Rename local titles](docs/ORGANIZATION_TOOLS.md) with a configurable counter, prefix, suffix or literal replacement. Preview only the changed titles. Resolve conflicts across the library before applying and use Undo last batch to restore the original titles.

## v0.10.17 · Unreleased

Reject incomplete WebM and Matroska containers at import. Check that saved web media matches the reviewed download and honor cancellation at final progress. Recover the local AI request slot when a phone disconnects during library checks.

## v0.10.16 · Unreleased

Append audio files without replacing your feed playlist. Open Manage tracks to start from a specific track, move it or remove it. A lost read permission no longer blocks the other tracks.

## v0.10.15 · Unreleased

Choose a GIF frame in reverse image search. Step through frames or drag the slider to prepare a local JPEG, then decide whether to share it. Large or unsupported animations retain the first-frame option when decodable.

## v0.10.14 · Unreleased

In an on-device library, undo the last batch of tag additions, folder assignments, ratings, names, descriptions or source links. Review the affected count and library before restoring. Matching selections leave the catalog unchanged.

## v0.10.13 · Unreleased

- [Open available libraries](docs/MULTI_LIBRARY.md) from the picker in one tap. Keep management on the row menu and show storage warnings on the connection screen.
- Use arrow keys, Home and End in Settings. Reordering Quick controls now skips unavailable entries and keeps keyboard focus on the moved row.
- Test Android touch feedback and see the platform response. No new permissions are required.

## v0.10.12 · Unreleased

- [Find and revise saved searches](docs/ORGANIZATION_TOOLS.md#saved-searches) by name, folder, tag or property. Review old and current rules before replacing filters and sort. Keep pins and Feed entry points.
- Confirm deletion and use Back to discard edits before leaving the list. New Android clients reject stale or wrong-library saves. The browser checks for intervening changes before writing.

## v0.10.11 · Unreleased

- [Fine timing](docs/VIDEO_TOOLS.md#fine-timing-and-gif-loops) narrows the scrubber to two seconds and changes nudges to 10 ms. Older decode requests can no longer replace the preview during a new drag.
- Preview forward, reverse or ping-pong GIF loops with a frame count and planned loop time before encoding.
- Invalid end times focus the end field in the range editor.

## v0.10.10 · Unreleased

- [Review responsive image sizes and queue selected links from one page](docs/WEB_CAPTURE.md#collect-from-one-page). Each preview and save stays explicit.
- Choose an existing local folder for the current and remaining web captures. Clear it at any time before saving.
- [Review media by source website](docs/LIBRARY_INSIGHTS.md#source-websites) within one on-device library.

## v0.10.9 · Unreleased

- [Review a list of links](docs/WEB_CAPTURE.md#collect-links) from Android Share or paste. Set common tags and decide on each preview separately.
- Combine minimum and maximum pixel dimensions with exact ratios in Filters → Properties. Use equal minimum and maximum values for an exact dimension.
- Identify the specific Media3 APIs used for playback, seeking and diagnostics.

## v0.10.8 · Unreleased

- Filter catalog dimensions by exact aspect ratio under Properties. Save exact ratios in on-device libraries only.
- Reduce temporary allocations in tag filtering and sync planning.

## v0.10.7 · Unreleased

- Try [local model selection, single-message chat and reviewed image suggestions](docs/LOCAL_AI.md) with explicit desktop opt-in.

## v0.10.6 · Unreleased

- Guard import completion on Android 8 and apply navigation bar appearance only where supported.
- Compare two loaded JPEG or PNG images in [Media Wall](docs/IMAGE_TOOLS.md#compare-two-images-in-media-wall). Move the divider with touch or arrow keys. Check sampled brightness distributions with **Tones**.

## [v0.10.5 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.5) · Capture, editing and Media Feed · 2026-12-30

- Review filtered selections and public metadata in [Web capture](docs/WEB_CAPTURE.md). Share individual links without installing an extension.
- Zoom video and create [markers, storyboards and derivatives](docs/VIDEO_TOOLS.md). Edit a [still image](docs/IMAGE_TOOLS.md) with crop, rotation, scaling and markup.
- Listen to selected local tracks and control automatic advance in [Media Feed](docs/MEDIA_FEED.md).
- Find related items, [review new imports and apply presets](docs/ORGANIZATION_TOOLS.md). Compare [local previews](docs/LIBRARY_INSIGHTS.md) or explicitly share a [search poster](docs/IMAGE_SEARCH.md).
- Switch on-device libraries from the picker. Return to the gallery from Library & backup. Find media fit and playback in **Viewer & playback**, separate from Appearance. **Quick controls** contains navigation and shortcut preferences.

## [v0.10.4 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.4) · Local libraries and playback · 2026-12-30

- Prepare an independent [local library](docs/LOCAL_LIBRARIES.md) for existing Eagle downloads, retaining the original connection and its pending changes. Add selected Eagle originals without enabling uploads.
- Use **Add media** for Files, photos, web links, paste and compatible keyboard media. Keep unrendered files in the local library and use **Original file** for inspection, export and opening in another app.
- Use [native video playback](docs/VIDEO_TOOLS.md#playback-in-v0104) in the detail viewer and Media Feed. Handle transfer and decoder errors separately, support additional containers and keep existing editing tools.
- Improve GIF timing, frame navigation, preview limits and automatic cleanup. Add [Media health and Media diagnostics](docs/MEDIA_HEALTH.md).
- Focus the [Test Lab](docs/TEST_LAB.md#android-reference-profile) on one Android 17 phone profile and the two corresponding browser orientations.

## [v0.10.3](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.3) — Standalone libraries and media tools · cumulative Beta

- v0.10.0 adds [independent Android libraries](docs/LOCAL_LIBRARIES.md), managed originals, ZIP backup and restore, immersive Media Feed, bulk metadata and organization shortcuts.
- v0.10.1 adds [manual two-way links](docs/LIBRARY_LINKS.md) to one Eagle folder, exact file comparison, receipt reconciliation and per-field decisions without automatic deletions.
- v0.10.2 adds [reviewed web capture](docs/WEB_CAPTURE.md) through Android sharing and optional browser extension source.
- v0.10.3 adds [video frame and animated GIF export](docs/VIDEO_TOOLS.md). Install over v0.9.4 to keep existing pairings and data.
- Keep the destination library open throughout experimental desktop transfers. [Real Eagle verification](https://github.com/Tintos-ui/WingShelf/issues/15) is still pending.

## [v0.9.4](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.9.4) — Cumulative Beta

- Upgrade directly from v0.9.0. The v0.9.1–v0.9.3 milestones below are included in this Beta.
- **Experimental media import.** Real Eagle acceptance remains open in [#15](https://github.com/Tintos-ui/WingShelf/issues/15). Keep the active desktop library open for the entire transfer. A change during a native write can leave its destination uncertain.
- Open a vertical feed from Gallery actions with the current filters and order. Scroll freely or snap to one item. Switch Fit and Fill, shuffle or start a timed advance. Return to the original gallery with Back.
- Limit playback to the active item and release off-screen resources. Keep automatic advance off on entry and stop it at the end.

### v0.9.3 — Library Insights & Organization (included in v0.9.4)

- Explore the active catalog, downloaded data, tag and folder usage and completed imports. Preview items missing tags, folders, descriptions or sources. Return to the previous gallery without applying any automatic edits.

### v0.9.2 — Metadata Inspector (included in v0.9.4)

- Inspect supported embedded metadata and technical properties locally in Android media details and import review. Compare the file with catalog, pending or draft values. Select individual fields explicitly and keep location data out of mapping.
- Add a separate, populated upgrade check from the previous development commit alongside Stable and published Beta checks.

### v0.9.1 — Mobile Media Import (included in v0.9.4)

- Stage private media copies from Android sharing and pickers. Review metadata and an explicit destination. Keep the queue across restarts and distinguish unresolved transfers from retryable failures.
- Sync manually from the gallery, including confirmed imports and saved download selections. Hold to manage per-library automation. [Connect supports an opt-in import bridge](docs/MOBILE_IMPORT.md). Real Eagle acceptance is pending.

## [v0.9.0 — Multi-Library Support (Beta)](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.9.0)

- Choose a paired library from the drawer or **Manage libraries** on the connection screen. Add another QR pairing and give each library a local display name.
- Keep the existing pairing, offline data, pending edits, Trash and sync settings on upgrade. Preserve offline copies when a different library is active in Eagle. Disconnecting removes the credential only after confirmation and preserves local data.
- Verify the authorized library during catalog and media access. Keep permissions, custom order, history, saved searches and offline changes separate across identical media IDs.
- The [multi-library guide](docs/MULTI_LIBRARY.md) explains inactive libraries and the limits of disconnecting. Stable remains v0.8.11.

## v0.8.11 — Trash & Storage Management

- Show Android-restored local-only media in the connected All Media gallery, with local thumbnails/originals, an explicit Local indicator, search, sorting and pagination. Prefer live Eagle records when available; restore and permanent deletion remain independent.
- Search, filter and sort local Trash across its full catalog; long-press selection, a compact action footer, direct restore in detail and a separate menu for Empty Trash.
- Manage individual media and folder download exclusions and permanent local deletion exclusions from Sync. Paired, bounded thumbnails and metadata are available while connected; unavailable rows retain their IDs. Allowing an item does not modify Eagle or force a download.
- Storage overview breaks down on-device app files, deduplicates linked originals and clears only WebView HTTP and in-memory preview caches, not originals, Trash, settings or updates.
- Introduce six-perspective feature scenario plans, opt-in release-specific emulator stages and lightweight regression tests for restored media. The connected move/restore and management scenarios passed on both emulator profiles. All 216 checklist entries and the independent signed-asset verification passed for released commit `dea3e793`; physical-device acceptance remains pending.

## v0.8.10 — Independent Trash & Navigation

- Android Trash stores its own protected originals, thumbnails and posters. Moving online media secures an Android copy first, then requests the authorized Eagle Move to Trash operation; offline moves are local only.
- Restore to the offline library, permanently delete or empty the local Trash independently of Eagle. Persistent per-library exclusions prevent unwanted automatic redownload; explicit re-inclusion is available for permanently deleted items.
- Group settings by Navigation, Appearance, Media viewer, Playback, Interaction and Privacy; keep content scrollable in short landscape viewports. Show Media Wall directly among selection actions.
- Retain existing pairing, metadata journal, download settings and identifiers. Test Lab adds local-storage and emulator Trash scenarios. All 205 checklist entries and the independent signed-asset verification passed for the released commit `6e14d7d`; real-device acceptance remains pending.

## v0.8.9 — Refinement & Quality of Life

- Trash: improve scoped thumbnail/original resolution for name differences and API responses that omit the deleted flag; explicit active items remain blocked. Stream original media using validated read-only file handles and byte ranges.
- Open Trash images, GIFs and videos in the existing viewer, including metadata display, swipe within the current page, zoom and fullscreen. Keep Trash separate from active search, edits, downloads and sync. Restore and permanent deletion remain desktop-only until supported operations can be verified.
- Compact contextual selection controls, Select & Manage, refined Tag Manager actions, clearer Folder Manager hierarchy, balanced small-result grids, and optional Media Wall titles.
- Folder color/icon customizations and folder/saved-search Quick Access pins stored locally per paired library. Add customizable library shortcuts, uncategorized media and saved-search rename.
- Search suggestions surface saved and completed recent searches; provide history opt-out and clearing. Collapsible advanced filters include file format, orientation and minimum dimensions, consistently online and offline.
- General preferences include startup view, optional scrolling toolbar, separate landscape columns, native haptics and keep-awake. Preserve long-press selection, existing pairing and offline data.
- Real Android and Windows/Eagle acceptance remains pending; folder appearance is device-local and Trash restoration/permanent deletion remain desktop actions.

## v0.8.8 — Refinement & Bug Fixes

- Open Tag Manager directly to compact All Tags, Groups and Ungrouped tabs. Select with a dedicated checkbox or long press; normal tag taps still show associated media. Keep Merge Tags and Merge History in the overflow menu.
- Fit the manager into the actual mobile viewport, with independently scrolling content and a bounded in-view selection footer. Use shared mobile controls, visual group color swatches, visible selection counts and explicit group membership review.
- Remove tag favorites from the UI, including starred suggestions. Keep recent tag suggestions, saved-search favorites and existing persisted data.
- Preview and confirm removing 1–20 exact selected tags from matching active media. Preserve other tags, media files and group definitions. Recheck permissions and fingerprint, report partial completion; this is not deletion of a native tag definition.
- Read-only Trash grid now reads deleted item metadata within the currently authorized Eagle library. It can enumerate items omitted by the active Eagle API, including desktop-originated deletions, and reflect restoration/permanent deletion on reload. Page 120 rows at a time; load bounded static previews where available. Over-limit scans, unavailable files and skipped unsafe/unknown entries report status rather than silently presenting a complete catalog.
- Keep native Move to Trash through Eagle's documented API only. No library file writes, speculative restore or permanent-delete operation, or auto-purge. Protected folder scope and device revocation remain enforced.
- Clarify sidebar folder depth and compact download status; use a distinct icon for Remove Download.
- v0.8.7 device feedback confirms nested folders, assignment, Move to Trash and Remove Download with auto-sync. Physical v0.8.8 Android layout, on-disk Trash behavior and guided upgrade acceptance still pending.

## v0.8.7 — Library Management & UX

- Live gallery search processes Android keyboard composition updates as well as committed text; debounce and stale-request protection are retained.
- Dedicated Tag Manager with All Tags, Tag Groups, Ungrouped Tags, Favorites and Merge History; Merge Tags is a separate action. Existing merge/split and tag grouping safeguards remain.
- Folder Manager with hierarchy, counts, search, root/subfolder creation and editing. Prefer the live Eagle folder list while retaining library-info protection, bound post-write verification, and refresh rather than retrying an unconfirmed creation.
- Home from the WingShelf logo resets to All Media without removing saved searches or preferences. The fixed Five-Star shortcut is removed; rating filters and saved searches remain.
- Bulk Remove Tags presents the union of tags assigned to the selected media with per-tag item counts. Remove Download keeps the desktop item and the existing per-item exclusion from automatic media sync.
- Explicit, online-only Move to Trash for up to 100 items through Eagle’s documented native API, with authorization, partial-result reporting and removal of confirmed local downloads. Trash lists up to 1,000 items reported by Eagle; some Eagle versions may omit trashed items from their API data. Restore and permanent deletion are desktop-only; no automatic purge or direct library-file mutation.
- Guided Windows plugin updates wait for a complete manual Eagle exit, install verified files with backup and request a manual restart. The previous installer is still responsible for upgrades from v0.8.6.
- Existing Android and plugin identities, original signing key, pairing, offline data paths and edit journal are unchanged. Physical device and real Eagle acceptance remain pending.

## v0.8.6 — Tag Management & Live Search

- Live gallery search as text is entered; preserve advanced filter and sort access and existing Back behavior.
- Case-insensitive text, tag filters and duplicate-prevention during assignment, while retaining actual Eagle spelling and protecting ambiguous legacy identities.
- Dedicated Tag Manager: All Tags, Tag Groups, Other Tags, Starred, Merged Tags and Merge Tags; group detail, editing and contextual help.
- Record confirmed merges on the desktop per library; allow an explicitly selected destination among constituents. Preview and split current matching media into all recorded constituent tags without per-item history. Keep unrelated tags and report partial completion.
- Expandable media-folder hierarchy, explicit root/subfolder creation and folder name/description editing through Eagle's API.
- Favorite/recent tag shortcuts; copy tags from one media item and paste additively or explicitly replace tags on one or multiple selected items using the existing edit journal.
- No changes to the Android application identity, original signing key, pairing or existing offline data locations. Physical Android and Windows/Eagle acceptance remains pending.

## v0.8.5 — Navigation & Organization

- Dedicated library navigation for media folders, offline media, 5-star media, untagged media, expandable Tag Folders and direct access to saved searches.
- Tap the search field to open the unified text, filter and sort panel. Compact include/exclude tag controls and a persistent results action replace the extra filter button.
- Manage tags in separate All tags, Tag folders and Merge tags tabs. Tag Folders refer to Eagle's native tag groups, not media folders.
- Preview how many unique media items will be affected before merging up to 20 source tags into an existing or new destination. Require confirmation and a fresh matching preview; report partial completion if an Eagle API operation fails. Global edits remain disabled for protected libraries.
- Gallery, Viewer, GIFs and Videos settings tabs with category-specific reset; existing device preferences are retained.
- For future desktop updates, bring Eagle's main window forward before capturing a validated Windows window handle, request a normal application exit, and offer a visible, cancellable tray-quit fallback. Never forcibly terminate Eagle. The upgrade from v0.8.4 still uses that version's installer and may require manually quitting Eagle once.
- No changes to app identity, signing key, pairing, offline storage or existing editing permissions.

## v0.8.4 — Search & Tag Organization

- Shared live and offline search: names, descriptions, tags and source URLs; multiple included tags (all/any), excluded tags, untagged media, type, rating range, size range and import-date range. Combine with folder, offline availability and sorting.
- Save, load, rename, delete and favorite up to 50 device/library-scoped search profiles, accessible online and offline. Recent text queries are retained locally by the viewer.
- Expandable Eagle tag groups, accessible-library counts, recently used tags and favorites; optional device-local favorites and searchable tag manager.
- Create, rename, recolor, regroup and remove tag groups using Eagle's documented native API. Rename and merge tags globally only when connected, authorized and free of pending edits; confirmation required, blocked if protected folders exist. Group writes are disabled for groups containing unavailable tags. Older Eagle builds may not support all operations.
- Add or remove tags across up to 500 selected media items using the existing durable metadata journal, including offline editing and conflict protection.
- Consistent desktop header version. Existing pairing, signing identity, permissions and offline downloads are preserved.

## v0.8.3 — Bug Fixes

- Keep portrait detail editing in portrait when the Android keyboard appears; preserve media height while typing, keep text actions accessible and keep all five stars in one row.
- Keep rating controls mounted across sync refreshes. Apply local edit acknowledgements immediately and allow edits during the read-only metadata pull; retain conflict checks and the durable journal.
- Generate real paused video previews from authorized online or downloaded originals, with bounded decoding and memory caching. Unsupported codecs or unusually large range requirements may still require manual playback.
- Improve Windows update restart: use a verified normal application quit where supported, fall back to a normal window close, wait for full exit and verify the restarted process and loaded plugin version. Upgrading from an older installer may still require one manual restart.
- No changes to pairing, offline file locations, signing identity or library permissions.

## v0.8.2 — Interface & Workflow Refinement

- Edit name, description and source link in place, with explicit inline Save/Cancel; tap the stars to set or clear a rating.
- Add or remove tag and folder assignments from the current detail view. A responsive picker wraps selected tags, searches cached/accessible tags and keeps Done visible.
- Fix initial video detail posters and prefer decoded frames; choose 1, 2, 4, 8, 16 or unlimited concurrent visible gallery previews per device.
- Redesigned WingShelf Connect with Overview, Devices, Settings and Updates. Per-library editing authorization has a clear confirmation; security information appears on demand.
- Retire standalone browser access, password login and anonymous test mode in the production service. Existing paired clients, local media, journal, autostart, and signed updates remain compatible.
- Metadata sync, protected folder checks and conflict resolution are retained.

## v0.8.1 — Media & Editing Improvements

- MP4/WebM gallery posters and bounded, visibility-aware autoplay, with static, visible and downloaded-only preview modes, loop and mute options. Media wall respects gallery playback settings and stays muted.
- Direct pencil actions for titles, descriptions, tags, ratings, source links and folder assignments; open only the requested field. Conflict resolution retains the complete form.
- Searchable tag suggestions based on all accessible library items, including media not downloaded on Android. The per-pairing list is refreshed during metadata sync and cached independently of media files.
- Home dashboard with live/offline library access, synchronization, offline counts and update status. Connection details and pairing management are in the settings menu.
- Install & restart requests a graceful Eagle window close, waits for full exit, installs verified files, backs up the old plugin and attempts to relaunch the same Eagle executable. If Eagle stays in the tray, exit it manually; no forced shutdown.
- Existing app identity, signing certificate, edit journal, library permission and pairing are preserved.

## v0.8.0 — Editing & Two-Way Sync

- Native Android editor for titles, full descriptions, tags, ratings, source links and folder assignments.
- Per-library opt-in for paired Android metadata writes through the documented Eagle Plugin API. Browser and standalone access stay read-only.
- Persistent per-pairing change journal, optimistic field-specific conflict detection, idempotent retry, keep-mobile/keep-desktop/manual merge.
- Foreground automatic metadata synchronization enabled by default, separate from optional automatic media downloads; manual sync and pause controls.
- Metadata-only refresh of downloaded rows and navigation without re-fetching media; local drafts and failed changes are retained until acknowledged or explicitly discarded.
- Clear pending/conflict status in media details and the Sync screen.
- Larger installed/available versions, primary update action, prominent signed release notes, version history and advanced update options in both applications.
- Existing app and plugin IDs, signing identity, pairing and offline storage are preserved.

## v0.7.7 — Desktop update hotfix

- Fix an Eagle renderer / Node HTTPS URL-overload incompatibility that could prevent GitHub update checks with a listener type error. Use Node's URL implementation, string request URLs, and native request timeouts.
- Display update feedback directly below the check and download buttons, with useful error messages and the last check attempt per channel.
- Add a direct repository link and explain that public updates need no token.
- Provide a narrowly scoped, checksum-guarded recovery script for original v0.7.5 and v0.7.6 desktop installations; back up the original updater before replacement.
- Preserve the existing package signature, trusted redirect hosts, read-only library integration, preferences, and Android features. The Android version is incremented only to keep the shared signed-release format consistent.

## v0.7.6 — Secure defaults

- Fresh WingShelf Connect installs default to password-protected mode with manual start. Missing or invalid sign-in settings no longer fall back to password-free access.
- Password-free testing remains an explicit option with a confirmation and a clear local-network warning. Existing saved settings and pairing are preserved.
- Standalone Windows launcher documents password mode first and applies LAN access restrictions.
- Public-facing installation and security-reporting documentation.
- Compatible APK and signed update assets with unchanged package IDs and signing certificate.

## v0.7.5 — WingShelf (private development)

- Direct Android GitHub update checks, independent of pairing and desktop connectivity. Manual verified download and Android confirmation; paired-PC fallback remains.
- Stable and opt-in Beta channels, automatic throttled checks, no automatic installs or downgrades. Desktop supports token-free public downloads.
- Separate media-wall fullscreen control visibility timing (Immediately, 2/4/8 seconds, Never).
- MIT license, third-party notices and community feedback templates prepared.
- Original WingShelf icon and consistent WingShelf / WingShelf Connect names across Android, the desktop plugin and web viewer.
- English interface, application/error messages, accessible labels and current documentation.
- Clean Git baseline, with the previous version history preserved here as release notes rather than old source snapshots.
- Existing Android package ID, signing certificate, plugin ID, storage paths, library metadata and device pairing retained.

## v0.7.4 — Focus polish and signed updates (private testing)

- Improved Android focus transitions without replacing the WebView surface, avoiding black frames.
- Sorting moved to the filter menu; separate Shuffle action.
- Signed local/GitHub update packages, Windows DPAPI for private repository read tokens, and Android LAN installer with its own signature checks and system confirmation.
- Desktop update staging, backup and recovery if file replacement fails.
- Existing package identity, pairing, offline storage and read-only Eagle access unchanged.

## v0.7.3 — Compact navigation

- Combined native Android top bar, app menu and connection/sync status.
- Compact gallery actions, filter/sort menu, removable filter chips and sidebar dismissal by tapping outside.
- Adjustable gallery spacing and focus control visibility.
- Removed misleading still-frame control in native GIF playback; experimental controls available only with compatible GIFs.
- Consistent offline status and action icons.

## v0.7.2 — Custom gallery information and focus gestures

- Independent display options for format, offline indicator, media title and tags; media-only preset.
- Double tap toggles focus while preserving pinch and swipe.
- Compact tile and folder sync status, counts and last sync timestamps.

## v0.7.1 — Android navigation and selective offline storage

- Long press opens Organize and selects the touched item; Android Back closes UI layers one at a time.
- Individual, folder and multiple-item downloads/removal with persistent local exclusions.
- Offline-only filter in the paired live gallery.
- Native actions restricted to the paired WebView origin.

## v0.7.0 — Offline synchronization

- Local originals, previews, folders, tags, descriptions and metadata.
- Sync selected folders including descendants, or all supported media; paginated device-bound read interface.
- Incremental file versions, atomic local catalogs, storage checks, retry reuse and cancellation.
- Independent offline viewer, live/offline navigation and foreground automatic sync.
- No write-back or cloud service.

## v0.6.0 — Android companion app

- First installable Android app, native connection screen, QR scanner and fullscreen WebView integration.
- One-time pairing codes, persistent library-bound device credentials, encrypted Android credential storage and automatic reconnection.
- Desktop device management and revocation.

## v0.5.1 — Autostart hotfix

- Autostart setting saves immediately; waits for the authorized library to load on Eagle startup.
- Duplicate event handling, no duplicate launches or unwanted restart after manual stop; stops on a real library switch.

## v0.5.0 — Eagle desktop plugin

- Windows background service plugin with start/stop, local IPC, detection of Node.js and library-aware authorization.
- Optional autostart, LAN guard, real service/API status, QR/adapters, copyable browser address and recent browser requests.
- Bundled standalone viewer; no changes to the Eagle library.

## v0.4.2 — Direct organization and media wall

- Drag images directly from tiles to reorder, including selected groups and filtered views; no extra reorder-mode button.
- Independently reorder temporary galleries without modifying the main gallery order.
- Media wall for up to eight simultaneous images, animated GIFs or videos, with Fit/Fill, column count, fullscreen, shuffle and per-tile replacement/removal.

## v0.4.1 — Shuffle and temporary galleries

- Shuffle directly in main, temporary, detail and focus views, preserving custom order.
- Temporary galleries with independent search, filters, sorting, shuffle and local removal.
- Direct mouse drag and touch hold; native GIFs restored as default with optional experimental frame controls.

## v0.4 — Organization, zoom and GIF controls

- Focus Fit/Fill, hidden controls, pinch zoom and pan with swipe at normal scale.
- Experimental local GIF frame decoder with pause, frame navigation, speed/loop and bounded memory fallback.
- Selection mode, select all filtered results, temporary galleries, device-specific custom order and multi-item drag.

## v0.3 — Settings and fullscreen

- Password-free development mode with optional normal password mode.
- Browser fullscreen, automatic portrait/landscape adaptation, Fit/Fill and configurable gallery columns.
- Expanded sorting; separate GIF autoplay and video playback settings.
- Persistent per-device settings.

## v0.2.1 — Android touch hotfix

- Explicit touch events and shared gesture handling, preserving scroll and multi-touch.
- Improved touch focus and independent fullscreen exit.

## v0.2 — Swipe navigation and QR

- Three-panel media view with animated swipes, edge resistance, snap-back and bounded adjacent preload.
- Password visibility, integrated local QR code, immersive mode and preserved navigation position.

## v0.1 — First local web prototype

- Read-only local Node.js web viewer with dark responsive masonry gallery, folders, tags, full descriptions, animated GIFs, videos, password protection and Windows setup.
