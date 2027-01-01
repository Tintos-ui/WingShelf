# Organizing an on-device library

## v0.10.45 · Unreleased

In an on-device library select 1–100 media → Edit metadata → Description or Source link. **Fill empty fields only** protects every nonempty value, including whitespace. **Append note on a new line** preserves existing descriptions and skips an exact duplicate final note. **Replace existing values** is an explicit choice. Review names, existing excerpts and counts before applying. Close to cancel. Gallery actions → Undo last batch restores the previous values until another catalog change, library switch or activity recreation. No Eagle write or source download occurs.

## v0.10.44 · Unreleased

Open Filters → Rating, size & date. Choose today or the last 7, 30 or 90 UTC calendar days including today. Combine this with Missing description, for example. On-device saved searches refresh the dates on opening. Paging keeps the same dates. Undo new search removes the unchanged rule in its original library without changing any media.

Paired libraries can filter the current window. Choose Keep these dates fixed before saving there for compatibility. Check the date boundary on a phone and with a real Eagle library separately.

## Undo a batch

In Gallery actions, choose **Select & manage**, select up to 100 items, then open **Edit metadata**. Review and apply one change. To restore the previous values, open Gallery actions → **Undo last batch**. Check the library, field and number of changed items. Choose **Undo** to confirm or go back to keep the changes and the option to undo.

Only the last successful local batch can be undone. A new catalog change, switching libraries or recreating the Android activity ends this option. An unchanged selection keeps the previous option. Restoring updates modification times and removes tag names added by the batch. Media files stay intact. This action is unavailable in paired Eagle libraries and the standalone web browser.

## Saved searches

Open **Saved searches → Manage** in the drawer. Find a collection by name or by a rule such as **Not Color**. Tap the name to open it or **Feed** to play it. Pinning still adds it to Quick access.

To revise a collection, first set the desired gallery filters and sort. In **Manage**, choose **Edit** on the existing search. Review the saved rules and the current gallery below them. Editing the name alone retains the previous rules. Select **Use current filters and sort** to replace them, then choose **Save changes**. The search keeps its identity and pin. Paired libraries still restrict exact ratios and upper pixel limits for older viewers.

**Delete…** requires confirmation and removes only the saved search. Back discards an open edit, then clears a search within the list, then returns to the gallery. If another change is reported, reopen the list and review the newer rules. Current Android and Connect builds check the library and saved list revision together. Older viewers omit these fields. Browser-only storage checks for changes before saving, but simultaneous writes in different tabs cannot be made atomic.

## Organizing selections

Open **Library Insights** for the import inbox. Review up to 50 of the latest items with import timestamps. Use **Missing tags or folder** for a broader review, or choose the separate missing description, source, folder or tag lists. These are views of the current catalog. No additional queue or Eagle upload is created.

Choose **Organize** in a review gallery, or **Select & manage** in Gallery actions. Select up to 100 items and open **Edit metadata**.

- **Rename titles** changes catalog titles only. Choose **Numbered titles** for selection order with a starting number (0–999999) and minimum width (1–6 digits). Choose **Add prefix or suffix** to keep the existing title, or **Find and replace** for all case-sensitive literal matches. Leave the replacement blank to remove matching text.
- Check each changed line in the scrollable preview. Unchanged items stay untouched. A conflicting title blocks the batch even outside the current filter. Comparison trims edges, normalizes Unicode to NFC and lowercases the text. Revise the rule or close without applying. The native store checks the current library again before saving. Undo follows the same rules as other metadata batches.
- **Add tags** preserves existing tags. Suggestions use words repeated across selected titles. Tap a suggestion to edit the list. No remote request or automatic tagging is involved.
- **Quick actions** stores up to 12 rating, folder addition or tag presets in this library's viewer storage. Selecting one fills the review field. Only **Apply** changes items. Removing a preset does not undo earlier changes.
- A changed library, catalog version or selection requires reopening the review. Bulk changes use a single local index commit. Back up important data before large edits.

In item details, expand **Related in this view** to compare shared tags and folders among loaded items only. Each shared tag weighs three times as much as a folder match. Up to eight results link back into the same view. [Visual review](LIBRARY_INSIGHTS.md) and [external image search](IMAGE_SEARCH.md) have separate controls.
