# Library Insights and Media Organization · Android

Open the navigation drawer in the gallery and choose **Library Insights**. The header identifies the selected library. An on-device library includes its local originals. A connected Eagle view analyzes the authorized live catalog. An offline Eagle view covers the downloaded subset. Empty and unavailable results are distinct. A small offline copy can have very different percentages from the live library.

## Find incomplete metadata

Open **Filters → File properties** and select **Missing source link**, **Missing description** or both. Both requires both fields to be blank. Add a tag, folder or media type to narrow the results. Remove either condition using its chip. Whitespace counts as blank. An unavailable field in a partial snapshot is excluded. Results describe the catalog fields and do not check whether links work.

In an on-device library, save the filter as a collection or open the corresponding Media Organization group and save its rule. Reopen after editing to see remaining work. Filtered selections clear on metadata refresh so hidden rows cannot carry over into another batch.

Live results cover the authorized catalog and offline results cover the downloaded subset. Update Connect if it cannot confirm these conditions. Saving these rules is limited to on-device libraries because older paired viewers can ignore newer rules.

## Compare animated images

Choose **Media Organization** in the drawer for missing metadata, duplicate review and local color scans. **Library Insights** retains catalog counts, website groups, offline coverage and storage. Paired Eagle views can preview authorized groups. Color scans require local previews. Reference search and Compare & pick require an on-device library.

On a device with WebCodecs, use **Select & manage**, choose a single local GIF or WebP, then **More selection actions → Find similar images → Compare animation frames**. This explicit action reads local originals, including outside the current filter. It searches up to 12 GIF or WebP candidates at a time. Continue with **Scan next**. Close to cancel. Static WebP, missing media and oversized animations are skipped. Limits per file are 8 MiB, 2,097,152 pixels, 720 frames and 96 million canvas pixels across the sequence.

Eight evenly timed samples include held frames. The comparison tests circular offsets and requires at least three consecutive similar samples including two distinct patterns. The count describes overlap with the original search selection. It is neither an identity nor a confidence probability. Cuts, crops, speed changes and lighting differences can hide matches. Repeated layouts can look alike. Review suggestions manually. No automatic grouping, tagging, transfer or deletion.

## Find similar images

In an on-device library, open **Select & manage**, select one still or GIF and choose **More selection actions → Find similar images**. The search uses that preview as a fixed reference across the active library, including items outside the current filter. The existing visual groups compare only within each range of 120.

The first step checks up to 240 other previews. Choose **Scan next** to extend the search, or open **Compare & pick** to review up to 99 of the strongest matches so far. View your picks in a temporary gallery and use Back to return. Closing the search cancels remaining work. The search never moves files, edits metadata or writes to Eagle.

The score compares a small brightness pattern and color. Recompression or resizing can preserve a match. Cropping, rotation and poster choice can hide one. Flat, transparent or unavailable previews may be skipped. GIFs use posters only. Similarity cannot establish byte identity or decide which original to keep.

## Offline coverage

Open **Library Insights** from the live Eagle gallery. **In offline index** counts visible items with an ID in the selected library’s local index. **Not downloaded** shows the remainder. If several media types are missing, open a type to narrow the list. These groups cover the whole authorized catalog even when the gallery has filters. Hidden Trash entries and local IDs outside that catalog do not contribute.

- Open a group to preview a snapshot. After a download, reopen Insights for fresh counts. Back restores the earlier gallery. To request downloads, choose **Select & manage**, select items and choose **Save offline**. Opening a group never starts a batch transfer. Live previews can still use the network.
- During sync, refresh after it finishes. When disconnected, only the downloaded subset can be counted. Open the live view to check for missing items. An on-device library is independent. Use **Media health** to check its originals.
- An index match cannot establish whether the PC file changed or whether a decoder can play it. Open a sample offline to verify playback.

### Report a discrepancy

Expand **Library check report** and use **Select report text** to select it for manual copying. Review the text first. It includes software build, Android API, view mode, index state and counts. It excludes item IDs, titles, library names, tags, addresses and paths. It sends nothing. If reporting an issue, note which mode you used, the expected count, the observed count and the last action. Keep private media and identifiers out of public reports.

## Reading the numbers

- An item has one media type and one file format. It can belong to multiple folders and have several tags. Folder counts show direct membership. Nested folder paths identify the parent. Tag and folder counts therefore need not add up to the media total.
- The organization section identifies items without tags, folder assignments, descriptions or source links. These groups can overlap. Select a count to preview the matching media in a temporary gallery. Back returns to the previous gallery.
- **Duplicate review** groups identical files by SHA-256 when the on-device library has a content digest. Import already rejects identical local originals. For other files, **Possible match** means the file size, format, width and height agree. Compare the originals before removing anything. Items missing the necessary information are excluded from the comparison total. Download revision identifiers never stand in for file hashes.
- **Empty folders** lists folders with no direct assignments and no child folders in this view. **Unused tags** compares declared tags with current assignments using case-insensitive matching. It is unavailable when the tag catalog is incomplete, including downloaded subsets.
- Insights performs no automatic assignments, merges, edits, transfers or external lookups. A label describes what is missing. It does not imply that every media item needs every field.
- Downloaded bytes refer to the current local snapshot of the selected library. **Storage overview** uses the existing app-wide accounting, including caches and Trash. Its total can be larger.
- Eagle import history counts completed receipts from the current pairing on this device. The most recent 20 entries display a title, format and completion time. Drafts, unconfirmed transfers and desktop-only imports are outside this history. A receipt records an import even if the corresponding item was later removed from Eagle.

## Search a specific field

Open **Filters → Search in**, pick **Title**, **Description**, **Tags**, **Source link** or **Exact website**, then type in the existing gallery search box. The first four choices match partial text regardless of case. A tag query must fit within one tag. Use the tag filters for exact assignments. **All fields** retains the original search behavior.

For **Exact website**, enter a hostname such as `example.org`. Matching ignores case, protocol, port and path on the stored HTTP(S) source. A subdomain such as `art.example.org` is a different website. No browser visit or DNS lookup is needed. Use **Source link** for a path or a complete URL.

Clear the text to keep the selected field. Remove the field chip to search all fields with the same text. Reset clears both. On-device libraries can save a field with a query. Live use requires an updated Connect server that acknowledges the field. Offline searches cover the downloaded subset.

## Source websites

In an on-device library, choose a host under **Source websites** to open a temporary gallery. Save the group as a dynamic collection to include future imports from that hostname. Clear additional text before saving the host rule. Use search when there are more than eight hosts. Hosts come from saved HTTP or HTTPS source metadata. Paths, query strings, fragments and ports do not split groups. Subdomains stay separate. Selecting a group never visits the website. No groups are shown for paired catalogs. Above 4,096 distinct hosts the section reports its limit instead of presenting incomplete counts.

## Color and visual similarity (v0.10.5 Beta)

Open an on-device library or a downloaded offline subset, then choose **Media Organization → Color & visual similarity**. Select a range and tap **Scan**. The live desktop view cannot start this scan. **Cancel scan**, closing Insights or changing libraries discards results. Scanning makes no edits.

- Each range includes up to 120 still previews in catalog order, images first and then GIF posters. Only items in the same range are compared. Videos, unavailable posters and previews larger than 2 MiB are skipped. No original is requested by the viewer. Android may generate a bounded local poster from an on-device original.
- Tap a dominant color to open a temporary gallery. The most frequent color family on a 9 × 9 sample represents the preview. The result may differ from the subject color or another animation frame.
- A suggested set shares a color family and similar light-to-dark transitions with the first preview in that set. Low-detail or mostly transparent previews may have color results only. Crops, rotations and color changes can hide matches. Unrelated images can look similar. Compare the originals before taking any action.
- Fingerprints stay in memory during the scan. Results are snapshots and cannot be saved as dynamic rules.

## Work from a preview

1. Choose **Select & manage** or open the [Media feed](MEDIA_FEED.md) directly. Choose individual items or **Select all**.
2. Use **Edit tags** where editing is enabled. In an on-device library, **Edit metadata** also accepts 1–100 selected items. Add or remove one folder assignment while preserving other folders, or replace a rating, description or source link. Review the count and change before applying. If the library or selection changes, reopen the panel.
3. The next selection can reuse the last confirmed folder addition or rating. Its shortcut reopens the review screen. Each change needs its own confirmation.

## Compare and pick

1. In an on-device library, open a duplicate group or a visually similar set in **Media Organization**. Choose **Select & manage**, select 2–100 items, then open **More selection actions → Compare & pick**. To review suspected duplicates of your own, select 2–100 items in the main gallery, then open **Media Organization → Duplicate review → Compare & pick**.
2. Compare the fixed reference with each candidate. For sets larger than two, **Previous** and **Next** cycle through candidates. **Swap sides** puts the current candidate on the left as the new reference. Open **How does comparison work?** for help. Check title, dimensions, format, size and rating. Some items lack posters. A matching preview alone cannot establish identical content.
3. Use **Pick** on either side to toggle a choice. Picks stay with the item when it moves. Cancel or press Back to discard them.
4. Choose **Select picked items** to narrow the selection in its original order. **Restore selection** reverses the last reduction while that selection and gallery remain current. Leaving selection mode, changing the selection or refreshing the library can clear this temporary history.

No item is trashed, moved, renamed or tagged by picking. Use the existing metadata editor separately if desired. Connected and downloaded Eagle views retain their existing read-only Insights previews.

## Dynamic collections

Choose **Save collection** from a supported preview or **Gallery actions → Save as dynamic collection** after filtering. For example, open **Without tags**, select the GIF filter and save the collection. Open it again from **Saved searches** to see all currently untagged GIFs. A pinned search appears in **Quick access**.

Collections store filters and sort settings in the existing library-scoped search profiles. The original items stay in place. Type, format, folder, tag, untagged and uncategorized previews support this operation. Duplicate groups and missing text fields are snapshots and cannot be saved as live rules.

## Acceptance

The [test plan](../test-lab/versions/0.10.3.json) maps the v0.10.3 checks. On a device, try a multi-item folder change in a disposable on-device library and reopen the saved collection after editing a tag. See [project status](PROJECT_STATUS.md) for release and verification details.
