# From public Beta 0.10.5 to candidate 0.10.53
## v0.10.53 · Candidate

People & Characters supports moving links, splitting a selection into a new label and reviewing a merge with aliases and saved combinations. Undo is available before closing or making another change. Downloaded Eagle items support device-only labels in the offline view. No Eagle metadata is changed.

Web video downloader accepts short static DASH VOD with one clear AVC video and one AAC audio track. Review the result before saving an MP4. Protected players, live streams, byte ranges and audio-only files are unsupported. See [limits and tests](WEB_CAPTURE.md). Mobile Browser Extension source labels manifest links. An installed older extension does not acquire these changes with the APK.

On Android 10 and later, Local AI offers an experimental, single-session USB connection and model load check. It requires a separately isolated Linux runner. The release check cannot send prompts or media. Auto Tagger for phone files is debug-only. Existing paired PC library controls retain their local-only requirements.

## v0.10.52 · Development

Save an ordered temporary gallery as a separate device feed. Resume it without moving the ordinary Continue position. Open a working copy to reorder items. Compare & pick appears in duplicate and similarity reviews. For supported separate HLS tracks choose an explicitly labelled audio language before downloading. Language labels come from the source. Check real speech and audio sync separately.

## v0.10.51 · Development

[Web video downloader](WEB_CAPTURE.md#web-video-downloader) offers an explicit quality choice and a limited separate AVC/AAC join. Verify the actual saved copy offline. Compare video-quality.png, video-split.png and split-timing.txt. The emulator maps a reserved test hostname to an HTTPS loopback fixture in the test APK only. Real sites, phone playback and battery cost require separate acceptance. GIF encoding reuses palette storage. The isolated frame and tagger experiments remain outside the app.


## v0.10.50

[Media workflow review](MEDIA_MILESTONE.md) covers the video downloader, video export modes, feed controls and reviewed batch edits.

Video tools → Trim → Range… → Prepare MP4 trim. Review the first frame and measured duration. Discard, select Remove audio from MP4 copy and prepare again. Check No audio track before saving. The original stays in place.

## [v0.10.49 · Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.49)

Add media → Paste media. Review reported file types and destination before importing. For selections over 32, the breakdown covers only the first 32. File validation occurs on import. Check whether the keyboard offers an original animation or only a still, then reopen offline.

## v0.10.48 · Unreleased

Select mixed items out of order. Choose **Play selected in Media Feed**, enable Auto and check the last item. Back should restore the original selection and scroll position. Check that **Continue feed** still opens the previous regular position.

## v0.10.47 · Unreleased

Select a missing track and cancel once. Choose a different local audio file, check its original position, play, pause and remove it. Verify that other entries and original files remain.

## v0.10.46 · Unreleased

Open two saved search feeds in turn. Resume the first, change its filter to exclude the last item and check From start. Forget the position in Edit and verify the other search is unchanged.

## v0.10.45 · Unreleased

Select media with mixed descriptions. Check which names appear under Fill and Keep. Cancel, retry, apply, then undo. Repeat with a source link and check that append is unavailable.

## v0.10.44 · Unreleased

Save a local search with Last 7 days and Missing description. Clear it and reopen after UTC midnight. Check both boundaries, Undo new search, then compare a paired fixed range.

## v0.10.42 · Unreleased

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


Check [animation samples](LIBRARY_INSIGHTS.md#compare-animated-images) against an unrelated control. Confirm canceled searches leave selections unchanged. Check WebP stepping, static display and basic playback on the actual WebView.

Check both GIF trim edges and 60-second output, queue controls after choosing multiple local tracks and Back from library options via the switcher. Verify Firefox handoff separately with the [capture matrix](CAPTURE_HANDOFF.md).

[0.10.5](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.5) introduced capture review, editing, Media Feed and library tools. The [published 0.10.25 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.25) includes all workflows below except paged tag browsing, field search and dynamic website collections. See the [version history](../CHANGELOG.md).

| Workflow | Changes since 0.10.5 |
| --- | --- |
| Collect | Review labeled video and poster choices, return to page links after a redirect and skip stream manifests. Review shared or pasted links with common tags, choose responsive image sizes and reuse a local destination folder. Check captured bytes against the preview, reject incomplete WebM or Matroska containers and honor late cancellation. Android 8 import completion uses compatible APIs. |
| Transfer | Stop an unfinished file import while keeping completed items. [Export a verified original](LOCAL_LIBRARIES.md#export-an-original) and retry a backup if its catalog changes. |
| Check offline access | [Review offline coverage](LIBRARY_INSIGHTS.md#offline-coverage) in the live Eagle catalog, preview missing items by type and select a local report for troubleshooting. |
| Find and organize | In Filters, page through 40 tags at a time or narrow suggestions by group. Exact matches come first. Changing groups keeps selected tags. The limit remains 40 inclusions and 40 exclusions.  [Search one field](LIBRARY_INSIGHTS.md#search-a-specific-field) or save an exact website from Insights. [Find missing descriptions and sources](LIBRARY_INSIGHTS.md#find-incomplete-metadata), save local rules and clear stale filtered selections after edits. Filter by pixel bounds and exact ratio, review source websites and revise saved searches without losing pins. Undo the last local metadata batch. Rename titles with numbering, affixes or literal replacement and check for collisions beyond the visible selection. |
| Compare and edit | [Find similar images](LIBRARY_INSIGHTS.md#find-similar-images) from one local preview across ranges. [Shortlist local variants](LIBRARY_INSIGHTS.md#compare-and-pick) against a fixed reference and restore the prior selection. Compare JPEG or PNG images with a divider and sampled tones. Refine a clip in a two-second window with 10 ms nudges. Preview forward, reverse or ping-pong GIF loops. Choose a GIF frame for an explicit reverse-search handoff. |
| Browse and listen | Open available libraries directly. Navigate Settings and reorder Quick controls by keyboard. Test Android haptic feedback. Append, reorder or remove local tracks and keep listening when one loses permission. |
| Optional desktop assistance | [Review two to four PC images](LOCAL_AI.md#review-several-pc-images) and approve individual previews before starting a queue. Opt in to a local model for single-message chat or reviewed image suggestions. Recover the request slot after an interrupted library check. No automatic model installation. |

## Automated evidence

Use the [candidate evidence map](../test-lab/versions/0.10.26.json) with the exact commit's Test Lab audit. Synthetic fixtures exercise single-file export, selection and restore, catalog changes, capture recovery and editor interactions. A loopback mock covers provider behavior. These checks cannot establish real hardware, site or model compatibility.

## Physical Galaxy A56 checklist · pending

- Back up first. Upgrade with data retained. Export a synthetic original and compare bytes. Stop a batch, retry and restore a fresh backup separately. Switch between a disposable local library and a paired library, use Back in management and verify offline access. Compare the live report with the downloaded subset after disconnecting. Check a real Eagle import separately under [issue 15](https://github.com/Tintos-ui/WingShelf/issues/15).
- Share a permitted public link from Firefox Android and try the signed extension separately. Try a direct video link, use Page links after a redirect, cancel and retry, then check the destination folder, tags and playable bytes.
- Compare a word that occurs in one title and a different description. Switch fields, check Select all, save an Insights website and import a new matching item. Verify that subdomains stay separate.
- Save a local search for both missing fields. Fill a description on one disposable item. Check that it leaves the results and the next bulk selection. Compare live and downloaded items within each scope.
- Search from one local image for a resized copy beyond 240 previews. Cancel and restart. Open a similar set, pick a variant and restore the selection. Save a filtered search. Rename a subset with one hidden conflict, correct it, undo and reopen. Check titles, originals and the other library.
- Scrub a longer clip, export a GIF, compare frames and test zoom, haptics and playlist interruptions with a headset.
- Only with an opted-in PC and an available local model, try synthetic text and images. Select three PC JPEGs, skip one and confirm two. Cancel, reconnect and review the unfinished previews. Check that no edits occurred. Record skipped checks separately.

### 0.10.53 · physical A56 observations

| Workflow | Confirmed on the phone | Remaining limit |
| --- | --- | --- |
| Batch metadata | Rating and name changes worked well. | Remove was difficult to discover under Select & manage → Edit metadata → Quick actions. Folder Manager lacked delete on this build. |
| People & Characters | Created a label and confirmed the three selected items using Review links → Add links. | The label was hard to find outside its dialog. Confirmation worked, but the extra review step was difficult to discover. Plan an inspector chip and library filters in the redesign. No automatic matches. |
| Saved Media Feed | Naming, selecting and resuming a saved feed worked. | This does not verify migration of a bookmark originally created on build 951. |
| GIF creation | The revised controls were easier to use. Little speed difference was perceptible. | The experimental bounce optimization was absent. Frame export needs clearer inline guidance distinguishing a still, a six-frame storyboard and a JPEG archive. |
| Mobile Browser Extension | Firefox Capture 0.10.10 handed a detected Pixeldrain video to WingShelf and playback included audio. | Unknown delivery format. This does not establish DASH or HLS compatibility. |
| Web video downloader | A Reel page pasted directly into the app reached page discovery without a supported media result. A neutral DASH link produced a validation error on the phone, and tapping the input did not show a keyboard. | No confirmed direct Reel or control-stream import on this device. Page discovery, URL editing and stream retrieval require separate checks. |
