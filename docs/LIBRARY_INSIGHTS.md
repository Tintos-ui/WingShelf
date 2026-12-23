# Library Insights · Android development

Open the navigation drawer in the gallery and choose **Library Insights**. The header identifies the selected library. A connected view analyzes the authorized live catalog. Offline, the analysis covers the downloaded subset. Empty and unavailable results are distinct. A small offline copy can have very different percentages from the live library.

## Reading the numbers

- An item has one media type and one file format. It can belong to multiple folders and have several tags. Folder counts show direct membership. Nested folder paths identify the parent. Tag and folder counts therefore need not add up to the media total.
- The organization section identifies items without tags, folder assignments, descriptions or source links. These groups can overlap. Select a count to preview the matching media in a temporary gallery. Back returns to the previous gallery.
- Insights performs no automatic assignments, merges, edits, transfers or external lookups. A label describes what is missing. It does not imply that every media item needs every field.
- Downloaded bytes refer to the current local snapshot of the selected library. **Storage overview** uses the existing app-wide accounting, including caches and Trash. Its total can be larger.
- Import history counts completed receipts from the current pairing on this device. The most recent 20 entries display a title, format and completion time. Drafts, unconfirmed transfers and desktop-only imports are outside this history. A receipt records an import even if the corresponding item was later removed from Eagle.

## Acceptance

The [test plan](../test-lab/versions/0.9.3.json) covers a simulated import available live and in history after restart, a smaller offline collection, preview navigation, protection and large catalogs. Real-world comparisons remain part of physical acceptance. See [project status](PROJECT_STATUS.md) for the published versions.
