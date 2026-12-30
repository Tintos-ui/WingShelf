# On-device libraries on Android

WingShelf can own a collection entirely on the phone. No Eagle installation, account, network or pairing code is needed. A library marked **On this device** owns its originals. A paired library marked **Offline** contains the downloads for one Eagle pairing. Existing downloads, pending edits and pairing records remain separate.

## Start a collection

1. Choose **Create library** at first launch or in **Manage libraries**, enter a name and choose **Create on this device**.
2. Select **Import media**, then **Photos and videos** or **Choose files**. Review the destination name before confirming. You can also share images or videos from another Android app.
3. Choose **Description & cover** to add a description and select an image from the library. Rename the library from its menu in **Manage libraries**.
4. Open the library to browse, search, tag, organize folders and groups, edit details and play media. The library name in the toolbar opens the switcher.

### Import and storage

WingShelf makes a private copy. Removing the source file from the phone's gallery leaves this copy intact. Files must be JPEG, PNG, GIF, WebP, MP4 or WebM, with a matching file signature. Actual playback depends on the device's codecs.

- Select up to 500 files at a time. Each local original can be up to 2 GiB. Transfers to Eagle have a separate 256 MiB per-file limit.
- A batch publishes each complete file individually. **Stop** finishes the current file. A later retry skips identical originals already in this active collection, including renamed copies.
- Duplicate detection compares SHA-256 digests of the original bytes. Different encodings of the same scene can remain separate. Other libraries and Trash have independent contents.
- The catalog supports up to 50,000 active items and 32 MiB of serialized metadata, whichever limit is reached first. Keep room for the original copies as well as a backup.
- **Trash** keeps local files until restored or permanently deleted. No deletion in an on-device library is sent to Eagle. Permanent deletion frees the private copy and allows a later fresh import.

## Backup and recovery

**Back up before clearing Android app storage, uninstalling or changing phones.** Android app-private originals, including local Trash, are removed along with the app data.

1. Choose **Export backup** from the library's home screen. Save the ZIP to a private destination outside the app. It is unencrypted and includes the original bytes, metadata, folders, groups, merge history, saved searches, folder appearance, cover selection and local Trash.
2. Choose **Restore backup** and select an intact WingShelf backup. The app checks its structure, catalog digests, media sizes, signatures and SHA-256 digests. These checks detect damage. Only open backups from sources you trust.
3. Restore creates a new, independent library. Existing collections remain in place. Check its item count, originals and Trash before retiring an older copy.

Pairing credentials, Eagle links, transfer history, global app preferences and temporary previews stay outside the archive. Use **Connect Eagle** separately if needed. Linking and transfer require an explicit choice of destination and review.

## Verification

The JVM suite in [LocalLibraryTest](../apps/mobile-viewer/test/LocalLibraryTest.java) covers creation, private copying, digest matching, independent device identities, stale writes, atomic edits, nested folders, tag operations, local Trash, archive round trips and damaged archives. The Android stage **standaloneOffline** exercises the native create and import dialogs, a generated Android MediaStore source and a simulated picker result. It checks the rendered gallery after removing the source and recreating the activity, then returns to the previous paired library.

On a physical phone, try a mixed selection from the system picker in airplane mode, verify the media after reopening, then export and restore a disposable collection through your chosen storage provider.
