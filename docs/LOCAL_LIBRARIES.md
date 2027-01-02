# On-device libraries on Android

WingShelf can own a collection entirely on the phone. No Eagle installation, account, network or pairing code is needed.

## Upgrading from a paired library

At first launch WingShelf prepares a writable on-device collection for each existing Eagle pairing. The transfer runs offline. It includes downloaded originals, folder paths, metadata, saved searches, folder appearance and local Trash. Edits awaiting upload appear in the new collection. The original journal, conflicts, exclusions and upload receipts remain with their Eagle connection.

- WingShelf checks the new catalog before registering it. It reuses immutable files through hard links where possible and verifies copied originals otherwise. Relaunching resumes an interrupted transition without adding a second collection. If a library cannot be prepared, WingShelf keeps the original and retries at the next launch.
- Open **Manage libraries** to see on-device collections first and **Eagle connections** below them. Use **Eagle connection** on a migrated collection to browse the live catalog or review previous transfers in the **Eagle upload queue**. **Open on-device library** returns to the editable collection.
- Changes to either collection stay separate. Use **Import from Eagle** for PC-only media, or [manual sync](LIBRARY_LINKS.md) to review two-way changes. Adding, editing or deleting a local file does not authorize an Eagle write. Removing a local item leaves any separately retained download with its original connection.

## Start a collection

1. Choose **Create library** at first launch or in **Manage libraries**, enter a name and choose **Create on this device**.
2. Select **Add media**, then **Photos and videos**, **Choose files**, **Paste media**, **Web capture** or **Import from Eagle**. Review the destination name before confirming. You can also share content from another Android app. If you have several collections, select the destination in **Collect in library**.
3. Choose **Description & cover** to add a description and select an image from the library. Rename the library from its menu in **Manage libraries**.
4. Open the library to browse, search, tag, organize folders and groups, edit details and play media. The library name in the toolbar opens the switcher.

### Import and storage

WingShelf makes a private copy. Removing the source file from the phone's gallery leaves this copy intact. Storage and playback are separate. Known image and video types are checked against the file contents. Other files can be kept as attachments. Actual playback depends on the file's tracks and the available decoders. Pasting an animated original preserves that animation. Apps that share only a link or a still image do not provide the GIF bytes.

- Select up to 500 files at a time. Each local original can be up to 2 GiB. Transfers to Eagle have a separate 256 MiB per-file limit.
- A batch publishes each complete file individually. **Stop** discards an unfinished file at the next copy checkpoint. A provider may take time to return from a read. Files already committed or in the final catalog write are kept. A later retry skips identical originals already in this active collection, including renamed copies.
- Duplicate detection compares SHA-256 digests of the original bytes. Different encodings of the same scene can remain separate. Other libraries and Trash have independent contents.
- The catalog supports up to 50,000 active items and 32 MiB of serialized metadata, whichever limit is reached first. Keep room for the original copies as well as a backup.
- **Trash** keeps local files until restored or permanently deleted. No deletion in an on-device library is sent to Eagle. Permanent deletion frees the private copy and allows a later fresh import.

## Export an original

Open the item, choose **Original file → Export original** and select a destination. WingShelf checks the local SHA-256 before opening the output stream, then checks the bytes again as it writes. This requires two reads of the source. The picker itself may create an empty document. If the library changes, reselect the item. If verification fails, check **Media health** and discard any incomplete destination. A provider may report completion before physically syncing its storage. Verify important copies independently.

## Recover a missing Eagle original

When an otherwise valid catalog contains a missing or incomplete Eagle original with a saved digest and source record, the home screen offers **Media health** in a restricted mode. Run **Quick check**, select an affected item and choose **Download again from Eagle**. Open the corresponding library on the PC first. WingShelf accepts a replacement only if the saved pairing, item ID, revision, size, format and content digest match. It leaves local edits untouched. Close the sheet after each successful download to recheck the catalog. There is no automatic replacement of changed desktop media. For a damaged catalog or unavailable source, use an intact backup.

## Backup and recovery

**Back up before clearing Android app storage, uninstalling or changing phones.** Android app-private originals, including local Trash, are removed along with the app data.

1. Choose **Export backup** from the library's home screen. Keep the library unchanged while exporting. WingShelf rechecks the active catalog, Trash and organization settings before writing the completion marker. If the backup fails, discard the incomplete ZIP and retry. Save the ZIP to a private destination outside the app. It is unencrypted and includes the original bytes, metadata, folders, groups, merge history, saved searches, folder appearance, cover selection and local Trash.
2. Choose **Restore backup** and select an intact WingShelf backup. The app checks its structure, catalog digests, media sizes, signatures and SHA-256 digests. These checks detect damage. Only open backups from sources you trust.
3. Restore creates a new, independent library. Existing collections remain in place. Check its item count, originals and Trash before retiring an older copy.

### People & Characters in a local backup

Starting in 0.10.31, **Include labels** writes human-readable names, aliases and manual links (including Trash) to the **unencrypted ZIP**. Anyone with the archive can read them. **Without labels** keeps the earlier backup format. Neither option removes names already present in ordinary tags or notes. Version 0.10.30 stores manual links on the device only. Its older archives still restore, but cannot recover those links.

Review the label, link and saved combination counts before restoring. Backups with combinations require 0.10.42 or later. Label-only archives still work with 0.10.31 or later. Choose **Without labels** to leave the manual records out of the new library. A link must match both the restored item ID and its original SHA-256. Equal filenames or matching bytes elsewhere cannot attach a label. Missing or changed source links are counted and skipped on export. Malformed or mismatched references stop restoration. No face templates, AI vectors or Eagle credentials belong to the label records. Deleting a label later leaves earlier backups intact.

[PeopleBackupTest](../apps/mobile-viewer/test/PeopleBackupTest.java) covers identical originals in independent libraries, same-name variants, unassigned items, aliases, multi-assignments, old archives and rollback on provider or registry failure.

Older Eagle items can have names, source addresses or notes that exceed the current editing rules. A backup keeps those values as plain text. Restore uses a safe display name and leaves incompatible source or note fields blank. Open **Original file → View archived text** to read or copy the original values. Editing the restored item and backing it up again preserves this text.

Pairing credentials, Eagle links, transfer history, global app preferences and temporary previews stay outside the archive. Use **Connect Eagle** separately if needed. Linking and transfer require an explicit choice of destination and review.

## Verification

[LibraryUpgradeTest](../apps/mobile-viewer/test/LibraryUpgradeTest.java) covers interrupted preparation, verified local copies, pending metadata, Trash, read-only import, duplicate detection, archive round trips and targeted repair. The JVM suite in [LocalLibraryTest](../apps/mobile-viewer/test/LocalLibraryTest.java) covers creation, private copying, digest matching, independent device identities, stale writes, atomic edits, nested folders, tag operations, local Trash, archive round trips and damaged archives. The Android stage **standaloneOffline** exercises the native create and import dialogs, a generated Android MediaStore source and a simulated picker result. It checks the rendered gallery after removing the source and recreating the activity, then returns to the previous paired library.

On a physical phone, try a mixed selection from the system picker in airplane mode, verify the media after reopening, then export and restore a disposable collection through your chosen storage provider.

## Assign and correct manual labels

Open **People & Characters** from an item or from **Select & manage** with one item selected. Use **New label** for a person or fictional character and optional aliases. Search for an existing name or alias to link or unlink it. **Media Organization → People & Characters → Unassigned** opens a gallery of items without links. Existing gallery filters apply.

**Move or split links…** works on one item or up to 100 selected items. Choose the source label and another label, or choose **Split into a new label…**. Check the affected item names before confirming. Items without the source link are skipped. Other memberships and the original label remain, even if it becomes empty.

**Merge labels…** in Media Organization affects the entire library, including links to older revisions or Trash. Choose the name to keep first. The other name and aliases become aliases of the kept name. If this exceeds eight aliases, nothing changes. Review affected combinations before confirming. References follow the kept label, duplicate rules collapse and rules comparing a label with itself disappear. **Undo last change** reverses one operation before closing the dialog or making another change.

These are manual, device-private actions in local libraries and the offline view of downloaded Eagle media. The live catalog is excluded. Labels are tied to a library, item and exact file revision. They never edit files, tags or Eagle metadata. Removing a download can leave a label on the device. Use **Clear labels…** in that offline library before removing downloads if you want to remove all its labels. Only on-device libraries have the optional label backup described above.

## Compare manual labels

Open **Media Organization → People & Characters** in an on-device library with
at least two labels. **Combine labels** lets you find both names by alias and
inspect overlap before opening a temporary gallery. **Either or both** counts
a shared item once. **First without second** depends on selection order.
Change the second choice or cancel without saving anything. Only visible,
current item revisions are eligible. No inference, tag edits or Eagle writes.


### Search within manual labels

Start with a gallery query or apply a saved search. Open People & Characters
from Media Organization and choose a name, alias or two-label combination.
Each temporary range inherits your text, folder, tags, type and metadata
criteria. Counts in the label picker are library-wide. With no matches,
clear the search or filters in the temporary gallery. Return to the original
gallery to restore its filters. Saved searches retain only ordinary criteria.
Manual links stay local and no label is written to a tag.


### Saved combinations on this device

Choose **Combine labels**, select two names or aliases and tap **Save combination…**.
Pick Both, Either or both, or First without second. Up to 24 live combinations
share the same library-specific label file and one-step undo. They contain
only stable label IDs and an operation. Reversed order is distinct only for
subtraction. Reopen **Saved combinations** to show current results or remove
a rule. Removing a label removes its rules, even if a new label later uses the
same spelling. Undo the deletion before another edit or closing the sheet.

Saved Searches keep ordinary gallery criteria. Apply one first, then open
a saved combination to use both. The label rule does not store your search
history or matching items. From 0.10.42, **Include labels** also saves any saved combinations in the
unencrypted ZIP (format 3). Each export uses fresh keys to link both sides
of each rule to the labels in this archive. Restore assigns fresh local IDs
and preserves the order of **First without second**. Missing, duplicate or
foreign references stop the restore. **Without labels** omits combinations
as well. No combinations are inferred for older archives. A backup with
labels but no rules keeps format 2, and one without labels keeps format 1.
