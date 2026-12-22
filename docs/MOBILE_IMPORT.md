# Mobile media import · development only

**Release blocked.** The 0.9.1 development branch stages media on Android and exercises a transfer protocol against disposable Virtual Eagle libraries. The installed Connect service exposes no production import writer. The latest installable Beta remains [v0.9.0](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.9.0).

## Android collection and review

- Open **Import** on the connection screen or in the viewer menu. Use the Android share sheet, photo picker or file picker. With multiple paired libraries, choose which queue should receive shared files. The picker belongs to the selected library. The offline queue requires an existing pairing.
- WingShelf streams a private copy from the granted content URI. It reads a provider filename, format, size and an optional shared source URL. It never fetches that URL or modifies the source. It accepts up to 40 files per selection, each up to 256 MiB, in JPEG, PNG, GIF, WebP, MP4 or WebM. Header and trailer checks can reject unsupported or truncated containers but do not validate every frame.
- Exact duplicate detection compares SHA-256 digests of staged files and known local downloads in the current pairing. Eagle does not provide a verified whole-library digest lookup in this workflow.
- **Review** shows the file, size, source, title, tags and description. Choose the active pairing explicitly, select a visible folder and save the draft offline. To collect in another library, switch first and select the original again. No draft is reassigned by switching libraries.
- Transfer requires an authenticated, authorized destination, live folder validation and a separate confirmation per item. A receipt must match the transfer ID, library, server, folder, byte count and hash. A missing acknowledgement locks resubmission. **Check status** reconciles the original operation without resending bytes. Only an explicit non-commit result allows retry. Unsent drafts can be removed with confirmation. Completed test items retain a local copy and receipt in History.

## Why production import is disabled

The [native Item API](https://developer.eagle.cool/plugin-api/api/item) documents `eagle.item.addFromPath(path, options)` with folder IDs and a returned item ID. The [Library API](https://developer.eagle.cool/plugin-api/api/library) exposes the current path. The [library change event](https://developer.eagle.cool/plugin-api/api/event) reports a switch. None of these documents establishes that a pending import is bound to the reviewed library through completion. Checking the path before dispatch and after the acknowledgement cannot undo an intervening wrong-library write.

The negative control in [the transfer suite](../plugins/mobile-connect/viewer/test/media-import.test.mjs) models an asynchronous writer that resolves the current library late. It illustrates an unexcluded failure mode. It makes no claim that an actual Eagle build has been observed doing this. Production has no adapter, reports the capability as disabled and refuses requests before staging file bytes. A preference, a bearer token or a raw SDK object cannot enable it.

The synthetic adapter is confined to test fixtures and omitted from the plugin archive. It binds a single target and verifies the resulting media. Production release requires evidence that a supported native operation binds the target throughout the write, plus disposable-library tests of switching, permissions, folder protection, reconciliation and matching originals. Never write into Eagle's internal files. Keep the metadata inspector, insights and optional feed gated on this work.
