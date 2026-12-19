# WingShelf roadmap

The central [project roadmap](../../docs/ROADMAP.md) defines current proposed scope. Historical planned version numbers below are intentionally not commitments.

- v0.7: Offline catalog and local media copies, folder selection, incremental revisions, foreground automatic sync, storage checks, cancellation and reuse.
- v0.7.1: Android UX, folder status, individual/multiple downloads, offline filter, local exclusions, system Back and long-press organization.
- v0.7.2: Configurable tile information, media-only view, status/action icons and double tap focus.
- v0.7.3: Compact navigation, filter chips, gallery spacing and focus transitions.
- v0.7.4: Focus polish and signed local update flow.

## Possible future search features

Multi-tag search with AND/OR, active filters, consistent live/offline searching, optional NOT filters and saved searches; local tag categories, manual groups and optional local AI suggestions via Ollama. Eagle's original tags remain unchanged.

## Mobile imports and Firefox integration

The goal is to collect media while browsing, view the local library offline and deliberately import new entries into Eagle on the PC later.

1. **Android share menu:** accept explicitly shared media links or files from the browser, show an import preview and local offline queue, capture source URL, title, tags and target folder when available.
2. **Dedicated Firefox Android WebExtension:** develop an add-on using documented Android-compatible WebExtension APIs to pass selected media/links into WingShelf's import workflow. Do not copy the official proprietary Eagle desktop extension or assume it works unchanged. Prefer an official compatible extension or interface if offered. Do not collect pages/images without a user action.
3. **Import and write API:** plan independently and obtain approval first. Use documented Eagle operations, preview, type/size checks, device authentication, deduplication, idempotency and conflicts; avoid unrestricted filesystem write access.
4. **Later:** offline editing of tags/folders/descriptions and bidirectional sync with conflict handling. Current releases remain read-only.

Technical references:
- https://extensionworkshop.com/documentation/develop/developing-extensions-for-firefox-for-android/
- https://developer.android.com/training/sharing/receive
- https://api.eagle.cool/
