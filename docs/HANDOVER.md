# Handover and session workflow

## v0.10.54 · Development

The on-device library offers a local Auto Tagger sample preview. Regular builds cannot send these samples for inference. The USB development fixture uses synthetic responses. No Windows pairing or semantic search is included.

Edit pasted video links with the system keyboard. Review the size before downloading a fixed-length MP4 larger than 128 MiB. Finite HLS and DASH have a separate extended review action with storage and size checks. Long MP4 trims use keyframes and available storage. Bounce GIF export can reuse encoded frames. Removing a local folder retains media and supports immediate undo. Quick actions distinguish the last action from saved templates.

## v0.10.53 · Candidate

People & Characters supports moving links, splitting a selection into a new label and reviewing a merge with aliases and saved combinations. Undo is available before closing or making another change. Downloaded Eagle items support device-only labels in the offline view. No Eagle metadata is changed.

Web video downloader accepts short static DASH VOD with one clear AVC video and one AAC audio track. Review the result before saving an MP4. Protected players, live streams, byte ranges and audio-only files are unsupported. See [limits and tests](WEB_CAPTURE.md). Mobile Browser Extension source labels manifest links. An installed older extension does not acquire these changes with the APK.

On Android 10 and later, Local AI offers an experimental, single-session USB connection and model load check. It requires a separately isolated Linux runner. The release check cannot send prompts or media. Auto Tagger for phone files is debug-only. Existing paired PC library controls retain their local-only requirements.

## v0.10.52 · Development

Save an ordered temporary gallery as a separate device feed. Resume it without moving the ordinary Continue position. Open a working copy to reorder items. Compare & pick appears in duplicate and similarity reviews. For supported separate HLS tracks choose an explicitly labelled audio language before downloading. Language labels come from the source. Check real speech and audio sync separately.

## v0.10.51 · Development

[Web video downloader](WEB_CAPTURE.md#web-video-downloader) offers an explicit quality choice and a limited separate AVC/AAC join. Verify the actual saved copy offline. Compare video-quality.png, video-split.png and split-timing.txt. The emulator maps a reserved test hostname to an HTTPS loopback fixture in the test APK only. Real sites, phone playback and battery cost require separate acceptance. GIF encoding reuses palette storage. The isolated frame and tagger experiments remain outside the app.


## v0.10.50

Check mp4-audio.png and mp4-silent.png with the MP4 copy log lines in standaloneOffline. The synthetic source contains repeated video keyframes with variable timestamps and silent AAC. Verify audible sync, rotation and exported documents separately on hardware.

## v0.10.49 · Unreleased

Check rich-import.png and the final richCopies step in standaloneOffline. A separate test APK grants read-only access to a three-frame GIF and PNG, then revokes both after cancel and import. The API 37 receiver test injects ContentInfo. Real keyboard and context-menu delivery remain hardware checks.

## v0.10.48 · Unreleased

Check feed-selected.png with the selected IDs and scroll restoration in DeviceLabTest. The separate selectedFeedSandbox instrumentation entry requires an empty disposable profile. Review playback interruptions and touch targets on hardware.

## v0.10.47 · Unreleased

Check gif-saved.png after Save & open. The saved GIF now opens in a fresh viewer without a competing metadata reload.

Review music-repair.png and music-linked.png together. DocumentsUI uses a generated WAV in Downloads. Samsung picker, real audio output and interruptions still need physical testing.

## v0.10.46 · Unreleased

Check profile-resume.png and the two-image swipe, Android Back and resume in DeviceLabTest. The phone and real paired library still need acceptance.

## v0.10.45 · Unreleased

Inspect note-review.png, the standalone cancel and undo flow, and the mixed selection tests in BulkMetadataTest and insights-ui.test.mjs. Physical A56 acceptance is pending.

## v0.10.44 · Unreleased

Run the API 37 standalone save, reopen and undo flow. Compare rolling-search.png with the rule summary. Verify a real phone after UTC midnight separately.

## v0.10.43 · Unreleased

- In a Web Capture batch, **Review skipped** brings earlier skipped links back before the current item. Saved items stay out of the queue. Original links replace unsaved edits. Closing discards all pending links.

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


Start with [repository instructions](../AGENTS.md) and [project status](PROJECT_STATUS.md). This page describes how to exchange work between development sessions without duplicating a changing project snapshot.

## v0.10.29 · [Public Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.29)

- Browse Media Organization separately from storage and coverage.
- Step through animated WebP in compatible viewers. Compare sampled local GIF and WebP frames by explicit selection.

## v0.10.28 · Unreleased

- Adjust GIF start and end separately and preview up to 60 seconds.
- Manage playback and tracks directly in the feed playlist.
- Open library options from the switcher and return with Back.

## v0.10.27 development

Check the [tag browser plan](superpowers/plans/2026-12-31-tag-browser.md), [field search plan](superpowers/plans/2026-12-31-search-fields.md), [Test Lab scope](../test-lab/versions/0.10.27.json) and [device checklist](BETA_WORKFLOWS.md). Build 927 is the published Beta baseline.

## v0.10.25 Beta

Check the [queue plan](superpowers/plans/2026-12-31-review-queue.md), [test scope](../test-lab/versions/0.10.25.json) and [physical checklist](BETA_WORKFLOWS.md).

## v0.10.24 development

Review [metadata search](LIBRARY_INSIGHTS.md#find-incomplete-metadata), [test scope](../test-lab/versions/0.10.24.json) and [device checklist](BETA_WORKFLOWS.md).

## v0.10.23 development

Check the [video review plan](superpowers/plans/2026-12-31-video-links.md), [version evidence](../test-lab/versions/0.10.23.json) and capture-choices.png. Verify upgrades from 811, 923 and 924. Keep the [separate picker](superpowers/plans/2026-12-31-mobile-picker.md) outside the five app release files. See [Firefox update options](WEB_CAPTURE.md#firefox-update-options).

## v0.10.22 development

Review the [plan](superpowers/plans/2026-12-31-reference-similarity.md), [lab evidence](../test-lab/versions/0.10.22.json) and [physical checklist](BETA_WORKFLOWS.md). Check upgrades from Stable 811 and both independent fixtures for the published Beta and development build 923 and inspect reference-match.png. Keep perceptual candidates separate from exact duplicates.

## v0.10.21 development

Review the [coverage plan](superpowers/plans/2026-12-31-offline-coverage.md), [lab evidence](../test-lab/versions/0.10.21.json) and [physical checklist](BETA_WORKFLOWS.md). Check upgrades from 811, 907 and 922. Inspect coverage-live.png and coverage-offline.png. A live ID match cannot verify current original bytes.

## v0.10.20 development

See the [transfer integrity plan](superpowers/plans/2026-12-31-transfer-integrity.md), [lab evidence](../test-lab/versions/0.10.20.json) and [physical checklist](BETA_WORKFLOWS.md). Check upgrades from 811, 907 and 921. The emulator intercepts the document picker and compares exported bytes using a synthetic MediaStore destination. Verify other file providers separately.

## v0.10.19 development

See the [shortlist plan](superpowers/plans/2026-12-31-shortlist.md), [lab evidence](../test-lab/versions/0.10.19.json) and [physical checklist](BETA_WORKFLOWS.md). Check upgrades from 811, 907 and 920. Inspect shortlist.png and verify that selection and restore do not change the catalog version.

## v0.10.18 development

Review the [rename plan](superpowers/plans/2026-12-31-rename-review.md), [lab evidence map](../test-lab/versions/0.10.18.json) and [cumulative device checklist](BETA_WORKFLOWS.md). Check upgrades from builds 811, 907 and 919. Inspect rename-review.png and the persisted titles after undo.

## v0.10.17 development

See the [recovery plan](superpowers/plans/2026-12-31-capture-recovery.md) and [evidence map](../test-lab/versions/0.10.17.json). Check upgrades from 811, 907 and 918. Inspect capture-retry.png and the received original. The device fixture substitutes a local stream for HTTPS. Verify real provider behavior separately.

## v0.10.16 development

Read the [playlist plan](superpowers/plans/2026-12-31-feed-playlist.md) and [evidence map](../test-lab/versions/0.10.16.json). Check upgrades from builds 811, 907 and 917. Inspect music-repair.png. The playback fixture uses an app-owned MediaStore URI supplied directly to the player. Verify real picker permissions and route changes separately.

## v0.10.15 development

See the [implementation plan](superpowers/plans/2026-12-31-gif-search.md) and [evidence map](../test-lab/versions/0.10.15.json). Check upgrades from 811, 907 and 916. Inspect search-frame.png and the intercepted chooser result. Check the Firefox Android handoff separately on hardware.

## v0.10.14 development

Read the [batch plan](superpowers/plans/2026-12-31-batch-undo.md) and [evidence map](../test-lab/versions/0.10.14.json). Check upgrades from 811, 907 and 915. Inspect the batch-undo capture and standaloneOffline results. Verify cancellation leaves the current version intact and stale writers cannot overwrite newer edits.

## v0.10.13 development

See the [navigation plan](superpowers/plans/2026-12-31-direct-library.md) and [evidence map](../test-lab/versions/0.10.13.json). Verify upgrades from 811, 907 and 914. Inspect library-picker, touch-response and settings-feedback. Confirm the device response separately from perceived vibration. Recheck the preceding public Beta before integration and repeat all gates if that reference changes.

## v0.10.12 development

Review the [saved search plan](superpowers/plans/2026-12-31-smart-organize.md) and [cumulative checks](../test-lab/versions/0.10.12.json). Check upgrades from 811, 907 and 913. Inspect saved-rules, saved-replace and long-window. The longer clip repeats a synthetic keyframe at alternating intervals to test timing controls. It cannot prove motion accuracy. Recheck the preceding public Beta and rerun all gates if that reference changes.

## v0.10.11 development

Review the [editor plan](superpowers/plans/2026-12-31-precision.md) and [cumulative checks](../test-lab/versions/0.10.11.json). Check upgrades from 811, 907 and 912. Inspect fine-timing, loop-options and video-tools captures. The two-second emulator fixture exercises nudging and animated output. Verify narrowing on a longer clip, actual decoded direction, screen reader feedback and local save on hardware. Repeat all gates if the preceding public Beta changes.

## v0.10.10 development

Review the [collection workflow](superpowers/plans/2026-12-31-collect-organize.md), [parser limits](superpowers/plans/2026-12-31-responsive-capture.md) and [cumulative plan](../test-lab/versions/0.10.10.json). Check migrations from 811, 907 and 911. Update the preceding public Beta and repeat all gates if that reference changes.

## v0.10.9 development

Review [link batches](superpowers/plans/2026-12-31-share-list.md), [pixel limits](superpowers/plans/2026-12-31-dimension-bounds.md) and [Media3 contracts](QUALITY.md). Check upgrades from 811, 907 and 910 against the [scope](../test-lab/versions/0.10.9.json). Recheck the preceding public Beta before distribution and rerun the full lab after any change.

## v0.10.8 development

Review the [filter plan](superpowers/plans/2026-12-31-aspect.md) alongside the [test scope](../test-lab/versions/0.10.8.json). Verify upgrades from Stable 811, public Beta 907 and development 909. Reconcile and rerun if the public Beta changes. Keep paired inference and physical feedback separate.

## v0.10.7 development

Check the [local AI plan](superpowers/plans/2026-12-31-local-ai.md) and [evidence map](../test-lab/versions/0.10.7.json). Test migration from the public Beta and separately from build 908. If v0.10.6 is published before integration, update the previous Beta reference and repeat the full lab.

## v0.10.6 development

Check [comparison scope](superpowers/plans/2026-12-31-comparison.md), the [version plan](../test-lab/versions/0.10.6.json) and the live and offline comparison captures. Keep Firefox distribution, AI and resampling experiments separate. Require an independent review and all existing Beta gates.

## v0.10.5 Beta handover

Review the [cumulative plan](superpowers/plans/2026-12-30-cumulative-beta.md), [version evidence map](../test-lab/versions/0.10.5.json) and [current checks](KNOWN_ISSUES.md#v0105-checks). See [release evidence](PROJECT_STATUS.md#v0105-beta) for the published build. Record physical results separately from the emulator run. The developer XPI is outside the five signed release assets.

## v0.10.4 Beta handover

[v0.10.4 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.4) shipped on 2026-12-30 from [`bc95912`](https://github.com/Tintos-ui/WingShelf/commit/bc95912af7eff4f2dbf1f9713612527ff232fee5). See [project status](PROJECT_STATUS.md) for the exact run, signed asset verification and host memory advisory. Continue with the [Galaxy A56 and Eagle checklist](KNOWN_ISSUES.md#v0104-device-acceptance) using disposable media. Preserve the separation between local edits and pending Eagle transfers.

See the [phone results and GIF timing follow-up](KNOWN_ISSUES.md#observed-on-the-phone). For design discussion, review buttons that duplicate swipe gestures, the number of GIF controls and overlapping navigation across library management, Settings and the side shortcut menu. Preserve discoverability and accessible alternatives to gestures. Agree on any broader restructuring before implementation.

## v0.10.3 Beta handover

The [previous Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.3) shipped from [9bcf81d7e](https://github.com/Tintos-ui/WingShelf/commit/9bcf81d7ea5981e7d623575c6ae96e767d9ae597) on release/beta. The next step is physical acceptance with disposable media. Keep main and Stable independent. Check the [release plan](../test-lab/versions/0.10.3.json), [project status](PROJECT_STATUS.md) and [physical acceptance](KNOWN_ISSUES.md) before further release work.

## Starting a task

1. Read the current main branch commit and latest release, then check relevant issues, PRs and existing decisions.
2. Confirm the target branch and match the task to the [maintainer policy](DECISIONS.md#maintainer-policy). Identify any reserved decisions before implementation. For publication, record the channel and the [evidence and authorization](RELEASES.md) that apply.
3. Read the area-specific documentation and source needed for the task. Avoid treating archived summaries as current code evidence.

## Completing a task

- Review the diff and run applicable tests and asset checks. Keep release versions unchanged for documentation-only work.
- For a version candidate, follow the [Test Lab handover](TEST_LAB.md). Read the exact run's `release-review` artifact, compare scope and screenshots, and link the long checklist. Report automated passes, open engineering checks and the short physical checklist separately.
- Update the affected status, requirements, architecture, known issues, decisions, roadmap or changelog only where durable facts changed. Keep specialized guides accurate.
- Link the relevant issue/PR and commit. Record unresolved failures and physical-device tests that still need a maintainer.

A compact handover in the working conversation should contain:

```text
Scope:
Branch / commit / PR:
Implementation and documentation changed:
Verification performed (and not performed):
Open issues / acceptance:
Next action or decision needed:
```

A new session can recover implementation facts and public decisions directly from GitHub using those links. Do not publish private conversation contents, personal preferences unrelated to the product or real library data. Private decision notes may remain outside GitHub; record only the approved, public-safe outcome in the repository.

Current priorities are in [project status](PROJECT_STATUS.md) and [known issues](KNOWN_ISSUES.md). Proposed direction is in the [roadmap](ROADMAP.md).

### Offline UI timing · Build 940

The API 37 standaloneOffline instrumentation runs many workflows serially.
The device artifacts record 370.817 s in run 53017151631, 444.933 s in
53021576083 (added saved combinations and peer reconnect), then 457.860 s
in 53025539412 (two additional JPEG picker attempts). The latter leaves
22.14 s against the old 480 s shell watchdog. Build 939 raised this one
aggregate ceiling to 600 s for runner variance. None of these three runs
demonstrates an actual timeout. Different workloads and hosts preclude
attributing the 12.927 s difference to encoding. Build 940 logs the two
render-to-preview times and combined UI interval in device-37/logcat.log.
Keep individual deadlines, assertions, completion markers and job limit.
