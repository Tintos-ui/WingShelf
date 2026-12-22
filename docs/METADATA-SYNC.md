# Metadata editing and synchronization

## Tag Manager since v0.8.8

Open **Tag Manager** to the All Tags tab. Switch directly to Groups or Ungrouped. Search and sort by name, usage or recency. Tap a tag name to browse associated media; tap its checkbox or hold the name to select it. Tap more tags to toggle the selection. The selection footer stays in the dialog while the catalog scrolls independently; Back cancels the selection first.

- **Add to group** reviews additions to an existing or new group; a tag may belong to more than one group. Choose a color using the visual swatches. Search and select group members and review the count.
- **Remove from group** preserves tags on media. **Show media** opens matching media; for a group too large for one filter, the app opens a deduplicated temporary gallery.
- **Rename** is available for one tag; **Merge** preselects up to 20 sources for the preview/confirmation flow. The overflow menu also contains Merge Tags and Merge History.
- **Remove from media** previews how many active items carry 1–20 exact selected tags, then requests explicit confirmation. Existing metadata conflict checks and per-library permissions apply. This removes assignments, not native tag definitions, and leaves group definitions unchanged. Changes are sequential and partial progress is reported.
- Recent tag suggestions remain. The tag Favorites screen and favorite action are gone; earlier local favorites are retained in storage for compatibility. Saved-search favorites remain.

The gallery sidebar still expands groups in place. Physical-device layout acceptance remains open.

## Live search in v0.8.7

Enter a query in the gallery search field. Results refresh after a short typing pause (200 ms), including composition drafts from Android keyboards, without submitting the field or opening a dialog. The adjacent **Filters** button opens media type, tag matching, rating, size, date, sort and saved-search controls. Its badge counts non-text constraints, including an active folder. The clear-text button removes only the query; the filter panel's **Reset** still clears the entire search. Filters, saved searches and temporary galleries use the same search state. Older asynchronous item responses cannot replace results for a newer query. No automatic tag-suggestion popup was added. Physical Android keyboard and navigation acceptance remains open.

## Search and organization (v0.8.5)

Search profiles (including favorite profiles) are kept in private app storage scoped to the paired library. Older favorite-tag data is retained for compatibility but is not shown since v0.8.8. Deleting offline media does not remove them; removing the connection does. The same filters run against the live catalog and the offline snapshot. Offline results necessarily contain downloaded media only. Recent text queries are retained per viewer origin.

The tag organization catalog is pulled through the authorized native connection and cached separately from media downloads. Tag group changes and global rename/merge/split and media-folder structure edits are available only with a live connection, editing enabled for the current library and no pending metadata edits. Global changes are disabled when protected folders are present. Bulk tag assignment uses the existing conflict-aware journal, not a direct library-file write. In Tag Manager, the Merge Tags action can combine up to 20 source tags into one existing or new destination; the preview counts unique affected media and the server refuses a stale preview. A native confirmation is required. Multiple Eagle operations are sequential, not transactional: if one fails, completed operations remain applied, and the app reports the remaining tags. Refresh the catalog before retrying. Other new tags can be created by assigning them to media. Eagle 4 builds with the documented tag APIs are required for native management; unsupported operations fail without a disk-writing fallback.


Contextual help in v0.8.6 explains tag groups, ungrouped tags, the merge preview, filter matching, bulk tag editing, offline-only filtering, GIF playback and the two sync operations. Each information sheet includes a concrete example and is read-only. Closing it returns to the current screen without discarding selection or draft values. The Merge History view includes split-specific help and a concrete preview.

In v0.8.3, inline editing is temporarily blocked only while pending edits are being sent or catalog/media operations require exclusive access. The subsequent read-only metadata pull does not block new local edits; they remain in the journal for a later sync.

## Folder Manager, downloads and Trash

Open Folder Manager from the navigation drawer. Browse or search the folder hierarchy; create a root or explicit child and edit the name or description. If a folder operation is not confirmed, refresh and check Eagle before retrying.

In Organize → Edit Tags → Remove Tags, only names assigned to the selected items are available, with counts across the selection. Remove Download removes local copies and excludes individual media from future automatic downloads; it does not change Eagle. Saving offline again or resetting exclusions reverses that preference.

Starting with v0.8.10, Move to Trash secures a local Android copy before requesting a supported Eagle Trash move, when connected with per-library editing authorization and no pending edits. Offline moves affect Android only and never queue a later desktop move. The native confirmation explains the scope. Check Eagle if a desktop move is not confirmed; the local copy remains safe.

Open Trash from the drawer to browse local originals, thumbnails and media in the normal viewer. In v0.8.10, Restore returns items to the offline library; Delete permanently or Empty Trash removes local data only. Eagle restoration and permanent deletion are independent and desktop-originated trash is not imported. Trashed and permanently deleted items are excluded from automatic media sync. Use Allow deleted items again to clear permanent local exclusions if active Eagle originals should become eligible again. No automatic purge or direct Eagle file writes occur. Starting with v0.8.11, WingShelf also includes restored local-only media in connected All Media, identified by a Local badge. Eagle records take precedence if that ID is restored on desktop; device-only items cannot be edited in Eagle from the connected gallery. Trash supports search, media type and date/name/size sorting across the full local catalog. Restore can be requested directly from the media detail view. Sync > Manage download exclusions separates individual media, folders and permanently deleted local IDs; Allow again affects only the selected rule. An item still in Trash must be restored, not re-included. While connected, authorized metadata and bounded previews resolve current names; unavailable entries show their IDs. Storage overview reports file sizes without double-counting hard links and clears only temporary WebView HTTP and in-memory preview caches; update packages, local originals and active Trash remain intact.

## Enable editing

1. Open the desired Eagle library. Use a disposable test item or backup before the first write test.
2. Open WingShelf Connect. Stop the service, open **Settings**, enable **Allow mobile editing** and confirm, then start the service again. The checkbox is scoped to the currently open library and cannot be changed while the service is running.
3. Open WingShelf for Android. Existing pairing remains valid. Edit text fields directly and select Save; tap a star to set or clear the rating. Add assignments with + and remove them with ×. The tag and folder picker opens over the detail view.
4. Save the changes. The device saves a durable draft before sending it. The Sync screen shows pending edits and conflicts, and offers **Sync metadata now**.
5. In v0.9.1 development, manual sync is the default for new pairings. Tap Sync now for edits, approved imports and selected downloads. Hold it to enable foreground startup, reconnect or experimental periodic metadata sync. See [sync and imports](MOBILE_IMPORT.md). The published v0.9.0 Beta defaults to automatic metadata sync.

Only previously authorized paired Android devices can write. Standalone browser access has been retired. When offline, edits are available for downloaded items if desktop editing was last enabled. A disabled or revoked connection cannot transmit edits. Offline folder selection is limited to known cached folders; the live editor has the visible desktop folder list.

## Conflicts and recovery

Each changed field retains its original value. The desktop compares the fresh value before saving. Unchanged fields are not sent; different-field edits can coexist. If a changed field differs from both its baseline and the requested value, the entire item request is held for review. In **Sync → Review pending changes**, choose Keep mobile version, Keep desktop version (retains nonconflicting local changes), or Merge manually. Resolution uses the observed desktop version as the new baseline, so a further desktop change can raise another conflict.

Retries after lost acknowledgements are idempotent: if Eagle already holds the desired values, no second save is necessary. A failed transfer retains the draft and reports its error. Users can discard queued changes explicitly. Removing pairing warns that queued changes are discarded; deleting downloaded media does not discard the separate queue.

## Data handling and limitations

- The allowed fields are name, annotation, tags, star rating, HTTP(S) source URL, and existing visible folder IDs. There are no delete, import, original-file replacement, arbitrary path or shell commands.
- The HTTP service does not directly write Eagle metadata or library files. It delegates to the Eagle native plugin API (https://developer.eagle.cool/plugin-api/api/item), using getById() and item.save() and verifying the saved values. Library path and permission are rechecked in the native host. Protected folders are rejected.
- Eagle's documented save API does not expose a transactional compare-and-swap. Conflict detection is optimistic, so a simultaneous native desktop change in the short interval between comparison and save may still race. Avoid editing the very same item on both devices at the exact same instant.
- Metadata-only pulls keep the existing media bytes and refresh metadata/folder navigation. They do not download newly imported media, follow new folder selections automatically, or delete missing cached items; run the existing media sync to reconcile the selection. A subsequent full media sync may download a renamed or changed file if the original path/revision changed.
- Local HTTP is not encrypted. Use a trusted private network. The paired-device and signature security model remains unchanged.
- Auto sync is foreground-only, not an Android background service. Large libraries require paginated metadata refreshes; pause the operation from the Sync screen if needed.
- Automated tests use simulated Eagle APIs and a JVM for the native sync core. Real Eagle/Windows and Android installation and editing still require device acceptance.

## Tags

In v0.8.6, text search, include/exclude filters, AND/OR matching, saved searches and temporary galleries compare tag names without case distinctions. For example, `Sea`, `sea` and `SEA` match the same results. The filter list shows one entry per case-insensitive name. Existing Eagle spelling and exact legacy case variants remain intact; the management views retain those variants for deliberate rename or merge. A case-only rename changes spelling if no other matching tag exists.

When assigning a tag, the picker suggests an existing spelling instead of creating another tag. If several legacy variants match, choose the exact existing name. Bulk add skips an item when it already carries any matching spelling; explicit bulk remove removes matching case variants from the selected items. The desktop rechecks new assignments against the native tag catalog when supported, resolves a unique existing spelling without rewriting unrelated tags, and keeps exact conflict baselines. If the catalog is unavailable in an older Eagle build, cached picker and item-level checks still apply; full library-wide duplicate prevention then cannot be guaranteed. A spelling conflict involving a protected catalog is rejected without exposing hidden tag names. Existing libraries are never automatically merged. Physical Android/Eagle acceptance, including case-only rename in Eagle, is still pending.

The Android tag picker searches names from all accessible library items, not just downloaded media. The cache is private to the pairing and refreshed on metadata sync, including when there are no downloaded items. The live picker combines the accessible gallery catalog with cached tags and pending drafts; metadata sync refreshes the full cache. Existing tags retain their original spelling; new tags are only created by assigning them to the item. Tags found only in protected folders and unused tag-group entries are not exported. The offline gallery filter still lists tags present in downloaded media; the tag editor can use the full cached list. Clearing downloaded media retains the cached tag list; removing the pairing clears it.

## Acceptance checklist

- Install both signed components over a supported earlier signed version without uninstalling; confirm existing pairing, downloaded media, saved search profiles and pending edits remain.
- Verify editing is disabled until opt-in. Enable it and test each inline field on a disposable image/GIF/video. Check autocomplete, adding a new tag, removing an assigned tag and using the cached list offline. Confirm that the real Eagle UI reflects the changes.
- Edit the description in Eagle; run Sync metadata now. Open the offline copy and confirm new metadata without new media transfer.
- Disable auto metadata sync. Disconnect Wi-Fi, edit a downloaded item, close/reopen the app. Confirm pending changes remain. Reconnect and verify that nothing is transmitted until Sync metadata now.
- Test conflicting descriptions in both apps. Resolve with Keep mobile, Keep desktop, and Merge manually. Test changes to different fields of the same item.
- Disable editing on the plugin and restart it. Confirm new writes are blocked and queued drafts remain. Re-enable, then retry.
- Inspect both Update screens. Confirm versions, release notes, history, channel controls and local update fallback. Check that GitHub reports the installed version or a newer eligible release.

Record real-device results in the current [acceptance and known issues](KNOWN_ISSUES.md) evidence or a linked issue, separate from automated test results.


### v0.8.6: splitting, folders and tag paste

- **Merged Tags** lists recorded destinations, constituent names and unique media counts. A split previews the current matches, and then assigns all recorded constituents to each matching item. For example, Car + Automobile into Vehicle restores Car and Automobile on every current Vehicle item while leaving Blue or other unrelated tags untouched. Select Vehicle as a source during the merge if it should also remain after splitting. Individual original assignments are not stored. Previous, unrecorded merges are not inferred. A partial failure or bounded processing interval requires a fresh preview of remaining items.
- In the drawer, expand/collapse nested folders and use **+ New**, a folder's **+** and its edit action. The editor displays its parent; only creation and name/description edits are offered. Structure changes require an editing-enabled, unrestricted live library with no pending metadata edits.
- The tag picker shows available starred and recent names before the regular list. Copy tags from a media detail, then paste onto a single item or selected gallery items. Add preserves existing tags; Replace all tags explicitly removes unrelated tags. Both stage ordinary conflict-aware edits and reuse existing spelling rather than creating duplicate case variants.
- These are branch features. Native Java compilation, real Eagle API compatibility, and signed-package/Android verification are pending.
