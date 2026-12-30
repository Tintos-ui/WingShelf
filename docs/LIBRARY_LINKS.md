# Manual sync with Eagle

These instructions cover the v0.10.4 development branch.

## Import without a sync link

1. Open a collection on the phone and choose **Import from Eagle**. If prompted, select a connection or choose **Connect Eagle…** and pair using WingShelf Connect. Pairing from this menu keeps the current destination.
2. Select **All authorized items** or a folder including its subfolders. WingShelf first retrieves a list of items and their file revisions. Previously imported revisions already in the collection are counted separately.
3. Select individual originals or use **Select all**. Review the destination and choose **Import**. The app downloads selected originals, checks size and format, and skips byte-identical duplicates. The import preserves folder paths and media metadata. A changed desktop original can be imported separately.
4. Completed items remain on the device if interrupted. Repeat the import to continue. Read-only access is sufficient. This operation creates no sync link and sends no local files or edits to Eagle.

## Two-way sync

An **On this device** library works by itself. To exchange media, pair the desktop library once using **Manage libraries → Connect Eagle**. Open the on-device library again, choose **Sync with Eagle**, then choose the paired library and one authorized destination folder. Connect must support imports and editing. A disconnected record cannot be used for writes.

**Experimental.** Keep the intended library open in Eagle Desktop until the transfer has completed. A desktop switch during a native import may leave the destination uncertain. Use a disposable library for the first test. [Physical acceptance](https://github.com/Tintos-ui/WingShelf/issues/15) is pending.

## Review and apply

- Compare temporarily downloads the selected Eagle folder including subfolders into private staging. Allow enough space for the comparison and any originals you intend to keep. Choose a smaller folder if necessary.
- New items on the phone can be sent into this folder. New Eagle items can be copied into the phone library. Select the rows you want. Nothing is selected by default. Each outgoing original must fit the 256 MiB Connect limit. Local imports have a separate limit.
- A matching original in the selected scope can be linked without uploading it again. The comparison uses file contents. Different encodings are different originals. Skipped items may include unsupported files, missing links, originals replaced on the desktop or oversized uploads.
- Linked fields are title, description, rating, tags and source link. Independent changes can be applied together. If both sides changed one field differently, compare the values and choose which one to keep. Cancel to leave the review without sending.
- **Sync now** applies only the reviewed selection. Desktop edits use the original observed field values as a precondition. Connect 0.10.3 also verifies the reviewed folder assignments on each linked edit. If a file or permission changes, stop and compare again. Completed items remain saved. A missing upload receipt is reconciled with Connect before a retry.
- Folder structures stay independent. The destination folder determines where new uploads go. A remote move out of scope, deletion or a changed original does not remove or replace a local file. Local Trash operations do not propagate. No background job sends local media.

The toolbar sync action reopens the last destination for review. **Manage link** can switch the destination or forget it. Unlinking retains both collections and their transfer history. Restoring a ZIP creates a new local identity without any pairing or automatic link.
