# Eagle upload queue · Android

**Experimental and off by default.** Media import is experimental. Real Eagle transfers on Windows still need testing. Keep the destination library open on the PC until the transfer finishes. If the outcome is unclear, check both libraries and use Check status before any retry. Follow the real-host checks in [#15](https://github.com/Tintos-ui/WingShelf/issues/15).

## Manual sync

Tap the circular arrows beside Settings in the gallery or choose **Sync now** on the connection screen. This updates metadata, includes explicitly confirmed imports and refreshes the saved offline selection. The badge counts pending edits and confirmed imports. Orange indicates a conflict or incomplete operation. Hold the arrows, open **Settings → Synchronization** under Navigation or use **Sync** in the app menu to review the schedule.

Schedules are per pairing. New pairings start in manual mode. Explicit previous preferences survive an upgrade. **Sync when opening app**, **Sync when reconnecting** and **Continuous synchronization (Experimental)** work only in the foreground on the local network. Automatic downloads require their own opt-in. The connectivity check does not send files. Automatic sync never starts imports.

## Android collection and review

- Open **Import** on the connection screen or in the viewer menu. Use the Android share sheet, photo picker or file picker. With multiple paired libraries, choose which queue should receive shared files. The picker belongs to the selected library. The offline queue requires an existing pairing.
- WingShelf streams a private copy from the granted content URI. It reads a provider filename, format, size and an optional shared source URL. It never fetches that URL or modifies the source. It accepts up to 40 files per selection, each up to 256 MiB, in the [supported image and video formats](MEDIA_HEALTH.md#formats). Header and trailer checks can reject unsupported or truncated containers but do not validate every frame.
- Exact duplicate detection compares SHA-256 digests of staged files and known local downloads in the current pairing. Eagle does not provide a verified whole-library digest lookup in this workflow.
- **Review** shows the file, size, source, title, tags and description. Choose the active pairing explicitly, select a visible folder and save the draft offline. To collect in another library, switch first and select the original again. No draft is reassigned by switching libraries.
- Transfer requires an authenticated, authorized destination, live folder validation and a separate confirmation per item. A receipt must match the transfer ID, library, server, folder, byte count and hash. A missing acknowledgement locks resubmission. **Check status** reconciles the original operation without resending bytes. Only an explicit non-commit result allows retry. Unsent drafts can be removed with confirmation. Completed test items retain a local copy and receipt in History.

## Sending to the desktop

- **Save changes** keeps a private draft. **Confirm for sync** approves one revision for the next manual sync, even offline. Undo the confirmation to edit again. **Send to Eagle** can transfer one reviewed item immediately.
- In the stopped Connect service, enable editing and the additional media import permission for the active library. Start the service and keep this library open until the import completes. Both grants are required.
- The worker serializes confirmed files. The private plugin bridge checks the device grant, active path, authorized folder and file digest before calling [addFromPath](https://developer.eagle.cool/plugin-api/api/item). It rechecks active authorization after the call and verifies the returned item and original. A library change retires the service. WingShelf blocks pairing switches during the batch. A desktop change during the native call can still leave its result uncertain. Further items stop.
- A receipt loss triggers no automatic replay. An authenticated reconciliation request looks up a completed operation or retires a never-dispatched identifier before allowing a new attempt. A dispatched operation without evidence remains uncertain. Check the original Eagle library before any manual recovery.

## Verification boundary

Tests exercise the real worker and plugin code with a synthetic Eagle API and a separate Virtual Eagle server. Real desktop behavior during a switch, device provider permissions and on-device picker UX require acceptance. See the [Library API](https://developer.eagle.cool/plugin-api/api/library) and [library change event](https://developer.eagle.cool/plugin-api/api/event). No direct modification of Eagle's library files is used.
