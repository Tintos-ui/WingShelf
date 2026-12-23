# WingShelf Connect — Windows bridge for WingShelf

WingShelf is an unofficial Eagle companion. Its Android app can store local copies of selected folders, individual items or all supported images, GIFs and videos. Eagle on the PC remains the original library. The external HTTP Eagle adapter is read-only. Standalone browser access is retired; the live interface is for paired Android devices. Optional paired Android metadata editing uses the official Eagle native plugin API after explicit per-library authorization. No cloud service or public hosting is required.

## Development scope

The published v0.9.0 Beta supports multiple libraries. Later development branches add [confirmed imports](../../docs/MOBILE_IMPORT.md), the [metadata inspector](../../docs/METADATA_INSPECTOR.md) [Library Insights](../../docs/LIBRARY_INSIGHTS.md) and [Media Feed](../../docs/MEDIA_FEED.md). Native import is an explicit opt-in under separate [real-host acceptance](https://github.com/Tintos-ui/WingShelf/issues/15). Only use released packages to update an existing installation.

## Installation and upgrade

Requirements: Windows, Eagle with a library open, Node.js 22+, Android 8.0+, and the same trusted Wi-Fi/Ethernet network for live access and synchronization. No additional npm install or config.json copying.

1. In the previous plugin, stop the service. Install the approved .eagleplugin package through Eagle. The plugin ID remains unchanged. If direct updating is unavailable, install the new package after removing the old plugin, or use Eagle's developer options → Import Local Project → select the folder containing `manifest.json`. Settings and device credentials are stored in `%APPDATA%\EagleMobileConnect`.
2. Start the service on Overview. Existing network settings, autostart choices and paired devices remain valid. No browser password is needed.
3. Install the approved signed Android APK **over the existing app**, without uninstalling it. Package ID and signing certificate must match, and version code must increase. This preserves pairing, offline data and live settings.
4. Open WingShelf; if pairing is needed, select **Pair device** in WingShelf Connect and scan the short-lived QR code in the Android app. Manual pairing codes are also supported.

For the update manager, consult [the update guide](../../docs/UPDATES.md).

## Connection and library

- WingShelf Connect displays the real service/API status, local network adapters, one-time Android pairing codes. It can start automatically with Eagle for the authorized library. A library change stops the service. New library access must be authorized explicitly.
- The four navigation areas are Overview, Devices, Settings and Updates. The service requires per-device pairing, even when upgrading from a previously password-free configuration.
- The Android top bar combines connection/sync status, Settings and the app menu. Refresh, Sync, Live/Offline library, Connection and device pairing, and Software updates are available from the menu. The standalone viewer is no longer distributed.
- A device can be unpaired on the PC. This blocks future live access and sync. Offline files cannot be remotely erased from a disconnected device; remove them locally or remove the app's local connection.

## Gallery and focus

- The dedicated navigation drawer includes media folders, offline media, untagged and five-star media, Tag Folders and saved searches. Open the unified search panel from the search field to combine names, descriptions, tags and source URLs with included/excluded tags, metadata filters, offline availability and sorting. Saved searches are device/library-local. Use Shuffle separately.
- Organize: tap to select; drag directly from the image to reorder. On a touch device, hold briefly to enter Organize and select the item, then drag. Moving a selected item moves the selected block. Organizing, custom orders and temporary galleries only change the app view; they never modify Eagle.
- Temporary galleries let you search, filter, shuffle, reorder and remove items without changing the original gallery. The media wall displays up to eight large media items simultaneously; shuffle, replace or remove individual tiles, change columns and Fit/Fill, and use fullscreen.
- Gallery settings: Standard, Compact (5 px) or Seamless (1 px) spacing. Toggle format, offline status (Android), title and tags independently, or use Media only / All information.
- Double tap (desktop double click) on an image/GIF in detail view to enter or exit focus. A single tap shows controls; enable Fit/Fill, swipe navigation and pinch zoom. Media wall controls have an independent hide setting. Focus controls may hide immediately, after 2/4/8 seconds, or never. Native video controls retain normal behavior. On Android Back closes the topmost dialog, focus, detail or drawer before leaving the library.
- Native GIF playback is recommended. Experimental frame controls work only for supported GIFs within the decoder's memory limits; on fallback they are hidden. GIF autoplay, loop and playback controls, plus video preferences, are in Settings.
- The sidebar closes when tapping outside without opening the media behind it. The offline status displays a cloud/check icon, count and last saved time; a saved copy does not guarantee that the PC version is still unchanged.

## Offline synchronization

1. Connect the mobile app to the authorized desktop service.
2. Open **Sync** from the app menu, load folders, select the entire supported library or selected folders (including subfolders). Original file size is an estimate; previews and local metadata require additional storage.
3. Start sync; the progress view shows downloaded/reused bytes and skipped items. Switch to **Open offline library** when complete; the offline viewer does not require the PC or network.
4. In the live gallery, use folder actions or select individual items under Organize to save them offline. In either view, remove local copies without changing Eagle; items also selected by another folder rule are retained. Individual inclusions/exclusions are persistent; reset them in Sync if desired.
5. On the 0.9.1+ development line, tap the sync arrows for manual sync, including previously confirmed imports. Long-press for per-library settings. Opening, reconnect and continuous experimental sync never transfer imports. Optional automatic sync runs only while the app is in the foreground on the local network. Cancel preserves the previous complete offline snapshot. Completed files can be reused on retry. **Delete offline data** removes local files and partial downloads and disables automatic sync, not the pairing or PC library.

Sync uses device-bound paginated read plans, version-checked original files and previews, atomic catalog snapshots, file deduplication/reuse and a 64 MiB free-storage reserve. Obsolete file versions are cleaned up after a successful snapshot provided no open offline view still uses them. Limits: 50,000 supported media, 500 explicit folders, 5,000 individual inclusion/exclusion rules, and 32 MiB serialized catalog per selection. Start with a small library, particularly on devices with limited space or memory.

Live and offline views run at separate isolated WebView origins. Preferences and custom orders are initially independent per mode. Existing live preferences are not reset during upgrades.

## Security and privacy

- Use only a trusted local network. HTTP is not TLS-encrypted. Do not forward ports, expose the service to the public internet, or use a public tunnel.
- Catalog, media and sync endpoints require valid device pairing. The standalone browser viewer is no longer available.
- Paired Android devices can make supported metadata edits only after explicit per-library authorization. Offline edits are journaled and synced with conflict handling through the native Eagle plugin API; direct library-file writes and original-file replacement are not supported. The development import bridge requires a separate grant in addition to editing. See [metadata synchronization](../../docs/METADATA-SYNC.md). No library data is sent to GitHub. A library switch stops the service; invalid pairing blocks live access and sync but retains the already downloaded offline snapshot until locally removed.
- Android shortcuts use paired-origin actions rather than an unrestricted JavaScript filesystem bridge. The offline viewer uses a synthetic isolated HTTPS origin; it is not a public web server.
- See [Architecture](../../docs/ARCHITECTURE.md) and [Development](../../docs/DEVELOPMENT.md).

## Technical implementation

- `viewer/sync.mjs`: selection, subfolders, device-bound sync plans and file versions.
- `viewer/server.mjs`: Read-only HTTP Eagle adapter, authorized catalog/file endpoints and a narrow paired-device metadata bridge. All direct Eagle HTTP requests use GET; only the native plugin can save metadata.
- `apps/mobile-viewer/app/src/main/java/de/eaglemobile/viewer/OfflineStore.java`: private, versioned storage, atomic snapshots and cleanup.
- `SyncClient.java`: paginated plans, file-version/size checks, cancellation, storage reserve and reuse.
- `OfflineResources.java`, `ByteRange.java`: synthetic offline WebView origin and single HTTP byte ranges for video.
- `viewer/public/offline-api.mjs`: shared gallery search/sorting from the local catalog instead of the PC.

## Test checklist

1. Windows: service status, autostart, pairing QR, port conflicts and rejection of unauthenticated production access; verify that switching libraries stops access.
2. Android: upgrade without uninstalling, reconnect, test top bar and menu, live/offline transition, folder status and direct individual save/remove.
3. Gallery: verify dedicated navigation and unified filters, saved searches, sorting, Shuffle, organize, temporary gallery and media wall. Tap outside the navigation drawer, then use Android Back.
4. Gallery settings: spacing and metadata switches; restart to check persistence.
5. Focus: double tap both ways, pinch, swipe, Fit/Fill, rotation; test focus control timing. Native GIFs do not show unsupported frame controls; test an experimental GIF and fallback. Test videos.
6. Sync: small folder, subfolders, cancellation and retry, individual additions/exclusions, offline mode in airplane mode, and local removal.
7. Editing and organization: verify explicit write opt-in, offline journal, conflict review, Tag Folders and approved tag merges using disposable fixtures. See [metadata synchronization](../../docs/METADATA-SYNC.md).
8. Update: follow the [update acceptance guide](../../docs/UPDATES.md).

## Automated tests and optional browser test

Run `npm.cmd test` from the plugin source directory on Windows, or `npm test` on other platforms. No additional Node dependencies are required. The tests use artificial fixture media, mock Eagle endpoints, local HTTP/Range requests, simulated UI handlers, pairing, sync, and autostart regression checks. They do not touch the real Eagle library.

Java core tests live in `apps/mobile-viewer/test/OfflineSyncTest.java` and `PairQrTest.java`; the JVM tests use org.json 20240303, while Android uses its own org.json. The historical v0.7.3 optional mobile-layout test runs with Python and Playwright: start `node viewer/test/browser/serve.mjs`, then `python viewer/test/browser/v073.py <fixture-url>`. Use Playwright Chromium (`python -m playwright install chromium`) or set `CHROMIUM_PATH` to an installed compatible binary.

See [Development](../../docs/DEVELOPMENT.md) for SDK/Gradle requirements, deterministic packaging and APK signing. The original signing key must stay outside the source and build artifacts. Real Eagle and Android hardware testing remains necessary for device-specific behavior and performance.

Previous private milestones are documented in the [project changelog](../../CHANGELOG.md).
