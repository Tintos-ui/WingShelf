# Architecture

## Standalone Android libraries

A newly created standalone record has a random identity and no transport credentials. Immutable local snapshots own original bytes, metadata, folders and groups. Their storage refuses download clearing. DeviceLibraries controls picker, backup and restore actions. LibraryLink compares independently scoped originals in temporary storage and keeps a separate per-destination ledger of paired item IDs, field baselines and pending receipts. No link is included in an archive. Browser and video workflows enter through native review dialogs.

## Android playback and storage in v0.10.4

The one-time library upgrade uses a deterministic local identity for each existing pairing. It validates adopted bytes, stages the catalog and records the destination after verification. A legacy pairing retains its edit journal and receipts. See [local libraries](LOCAL_LIBRARIES.md).

Native video uses a WebMessagePort scoped to the current viewer origin. Android resolves item IDs against the displayed offline snapshot or the authorized Eagle connection. Progressive playback uses bounded authenticated ranges with a stable revision for live video. Media3 renders to a single TextureView. The viewer controls layout, gestures and transport. GIFs share a timed canvas compositor between detail and feed.

[Media health](MEDIA_HEALTH.md) uses local files, signatures and saved digests. A file without an internal renderer remains an inert attachment. Opening it explicitly grants another app temporary read access to that original. Diagnostics uses only bundled synthetic samples.

## Components and data flow

```text
Eagle Desktop API (127.0.0.1:41595, GET)
    ↑
WingShelf Connect (Eagle service plugin, Windows)
    ├── managed Node.js service (TCP 41732; local LAN)
    ├── paired-only live interface (Android WebView)
    └── paired Android client (individual device credential)
           └── offline catalog + selected media in private app storage
```

Eagle remains the source library. Optional metadata writes use the authorized native plugin API; the external HTTP adapter remains read-only. Autostart and pairing are bound to a specific library. Pairing information and plugin settings live outside the source directory; Android data normally survives a correctly signed APK upgrade.

## Structure

- `plugins/mobile-connect/`: retains the relative plugin file layout; `viewer/` contains the Node service, read-only HTTP API adapters, paired-device metadata IPC bridge and tests.
- `apps/mobile-viewer/`: Gradle/Java project. `MainActivity` coordinates native navigation, dialogs and WebView access; `Connection` owns pairing data. `SyncClient`, `OfflineStore` and `OfflineResources` implement offline media access. `EditJournal`, `MetadataSync`, `OrganizationStore` and `TagLibrary` handle persisted edits, metadata, saved profiles and accessible tags.
- The canonical web assets live in `plugins/mobile-connect/viewer/public/`. Use `scripts/sync_viewer_assets.py` to copy them into the APK assets. There is no second independently maintained web viewer.
- `plugins/mobile-connect/viewer/server.mjs` serves paired catalog/media requests and uses the managed worker bridge for native plugin operations. `js/metadata.cjs` and `js/tag-management.cjs` handle the authorized mutations in the Eagle host.
- Proposed new plugins may live under `plugins/`, browser extensions under `extensions/`. No mobile browser extension or mobile plugin ecosystem ships in the current baseline. Extract shared packages only when needed to preserve the installable plugin layout.

## Local data and GitHub

GitHub is intended for source code, tests with demo media, documentation and signed release packages. Library contents, tags, descriptions, databases and AI conversations are not synced to GitHub. LAN endpoints remain local; HTTP on the trusted home network is not encrypted with TLS. Since v0.8.2 the production service requires a paired device credential for all catalog, media and shared frontend assets. Legacy browser sign-in and anonymous access are retired, even for migrated test-mode settings. Pairing and local network settings are preserved.

GitHub credentials belong only on the authorized development or desktop device. Private desktop release downloads may use a minimally privileged read token. Public update checks on both components need no credentials. Android also retains the paired-desktop fallback. Keep the APK signing key and password backed up separately; a new key would prevent compatible APK updates. Never publish the key, even in a private repository or changelog.

## Update manager

The desktop imports a local package or downloads a signed GitHub release over HTTPS. Before installation it validates a trusted signature and checksums, product identity, version and compatibility. It stages the update and backs up the old desktop installation. Android can receive the update directly from GitHub or the paired desktop, verifies the APK, and uses the system package installer with user confirmation. Update artifacts are not distributed from development branches.

Stable and opt-in Beta checks are independent of library connections and throttled. Downloads and installations are user-initiated. GitHub release availability is separate from the desktop connection.

## Metadata synchronization (v0.8.0)

See [Metadata editing and synchronization](METADATA-SYNC.md). The native Android journal is independent of the media snapshot. The service validates native bearer authentication, library scope, visibility and the field allowlist before requesting a serialized native plugin save over private parent/child IPC. Eagle itself saves changes using its Item API. No standalone browser access is exposed.

## Search and organization

The shared search layer runs on the live catalog or the downloaded offline snapshot. Saved search profiles (with favorites) are kept per device/library by the native Android organization store. Legacy tag-favorite data is retained but no longer shown. The accessible tag catalog is cached separately from downloads. Eagle Tag Folders are native tag groups, not media folders. Global tag changes require a live connection, explicit authorization and confirmation; multi-tag merge operations may complete partially. Bulk item tag edits use the same durable journal as individual metadata edits. See [Metadata editing and synchronization](METADATA-SYNC.md).

For current source coverage and verification, see [Project status](PROJECT_STATUS.md). For durable architecture decisions and constraints, see [Decisions](DECISIONS.md) and [Requirements](REQUIREMENTS.md).


### v0.8.6: organization records and mutations

The desktop plugin owns merge records in private settings storage scoped by a hash of the authorized library path. Records contain tag names only, not media IDs or media history. The paired organization route builds split previews from a fresh visible library catalog and verifies a fingerprint before submitting per-item tag edits through the existing authorized native metadata bridge. Direct internal preview/finalization operations are not device-callable. A record is removed only after the remaining catalog verifies that current matching items have the intended tags. Folder mutations likewise validate the live folder catalog and call the native folder API. Global operations are disabled when any protected folders are present. Android keeps its existing per-pairing catalog and writes tag paste operations through its durable edit journal.

### v0.8.7: live folder catalog and Trash

The live Eagle folder endpoint is normalized into a parent-ordered catalog. Library-info protection flags are retained; protected ancestors, unknown parents and cycles do not grant media access. Folder writes remain native and are verified with a bounded fresh-catalog check. If Eagle accepted a mutation but the catalog does not confirm it, refresh rather than retrying the creation.

Trash reads are paired, live library-scoped and disabled for protected-folder libraries. The plugin lists only records reported with the documented read-only deleted flag; enumeration coverage varies by Eagle build. Native Move to Trash is explicitly confirmed, limited to 100 prevalidated IDs, and uses the original authorized IPC path. Confirmed Android downloads are removed without adding a permanent download exclusion, allowing a later desktop restore to follow the user's sync selection. Other changes are reconciled on media sync. No native restore or permanent deletion API is assumed. The installer uses a verified external job and a manual user-driven quit/restart.


### v0.8.8: Trash reader and compact organization

The managed server's Trash route is paired-only, online-only, scoped to the canonical active library root and blocked for protected folders. It reads a fresh active catalog, then enumerates only non-active `images/<id>.info/metadata.json` candidates in bounded concurrent batches. Require exact item ID, deleted flag and known folder memberships; reject symlinks, path redirects, malformed metadata, unknown memberships and over-limit reads. Recheck active library, folder protection and device authorization before serving results. The separate thumbnail route validates deleted status, exact scope and a bounded static image file (5 MiB); normal media/sync endpoints still exclude Trash. There are no disk writes. This is a compatibility reader for the observed Eagle library layout, not a supported native Trash enumeration API; validate on real Eagle. Native restoration/permanent deletion are not documented and remain desktop-only.

Tag Manager separates viewport header, scrolling content and bounded action footer. Global removal of exact tag assignments reuses the existing metadata editor, per-item base checks, fresh permission checks, fingerprint preview and partial-result reporting. It does not remove tag definitions or files. Old favorite-tag storage and legacy API responses are preserved; the new UI shows recent tags only.


### v0.8.9: read-only Trash media

The Trash deck is separate from the active gallery, filter, journal and download state. Paired, scope-checked `/api/trash/item`, `/api/trash/thumb`, `/api/trash/poster` and `/api/trash/media` routes serve deleted entries only. Resolve the original from the exact item directory using the documented thumbnail hint when safe, the known extension and exact or unambiguous original filename, and thumbnail variants based on the actual filename. Explicit active status, active-catalog conflicts, unknown memberships, path redirects, symlinks and revoked pairing are denied. Small gallery posters are bounded to 12 MiB; original media is read-only range streamed from a validated handle. The shared viewer reuses swipe, zoom, fullscreen and GIF/video settings; the read-only Trash grid holds one 120-item page and returns to it on Back. No active native video-frame cache, metadata edits, download, or automatic sync from Trash. Real Eagle/WebView acceptance remains pending. No direct file writes, speculative restore, or permanent-delete operation.

Folder appearance, pinned folders and saved-search shortcuts are stored in the private Android organization store per paired library. Search history records completed interactions only, remains independently configurable, and uses the shared online/offline filter model. No new Eagle folder metadata mutations are introduced.

### v0.8.10: independent Android Trash

`LocalTrashStore` owns private per-pairing copies of originals and previews, hidden-item state and restored-offline retention. Connected authorized moves use a separate staging store to secure originals before the native Eagle operation. A failed or partial desktop confirmation never discards the local copy; no later remote move is queued. Local restore and permanent deletion never call a desktop mutation. `SyncClient` receives durable per-library exclusions so trashed and permanently deleted items cannot be automatically reimported; restored originals survive desktop catalog omission. The Android-only local resource handler serves validated local media through the shared viewer. The older scoped remote Trash reader remains in the plugin for compatibility but is not the Android Trash source. No automatic purge or direct desktop file writes.

### v0.8.11: connected restored-media overlay

The native snapshot indexes explicitly restored IDs and exposes only those local rows and validated preview/original resources through a narrow read-only route bound to the current pairing. The connected viewer supplements its live catalog with restored rows whose IDs are absent from Eagle; live records take precedence, including after desktop restoration. Reuse shared search predicates and compact optional server sort projections to merge order before pagination. Older Connect versions preserve their remote order with the marked local restores first. The Local marker identifies independent device-only media; desktop editing and mixed-scope writes are not offered for those rows. Local-only re-trash uses the existing Android confirmation and never sends an Eagle mutation.

### Local storage and exclusion management

The native Sync screen queries only current pairing rules. Media/folder names and bounded thumbnails are resolved on demand from the authorized Connect routes; there is no second persistent catalog for excluded data. Permanent local deletion rules come from Trash tombstones minus active entries. Allow again removes only the requested rule. File accounting traverses app-private directories without following symlinks, deduplicates hard links by device and inode where available, and never deletes files. The cache action clears WebView HTTP cache and in-process video previews only.

## Multi-Library Support · v0.9.0 Beta

The Android encrypted registry accepts the single v0.8.11 record in place. Its first entry is the active pairing. Every record retains the existing device ID as the local storage key. Only the legacy record can import the unscoped WebView order. Connect binds the credential to the active library and returns a display name and opaque scope identifier. After the first verified identity, missing or different identities fail closed. Concurrent scope probes use separate request IDs from the serialized mutation bridge.

A switch waits for writes and syncs, retires the viewer, cookies, previews and generation, then opens the selected stores. Late asynchronous results are ignored. Inactive records are never polled. The public update channel is independent of library selection.

## Manual sync and imports (0.9.1 development)

`SyncPolicy` separates foreground events from connectivity probes. The per-pairing queue stores immutable confirmation revisions. Manual sync runs the confirmed batch, metadata and selected media through the serialized executor. The managed worker passes only a device-bound operation reference and a validated staging name to the private native import bridge. The plugin checks membership and scope again, reserves a receipt, invokes the documented Eagle API and verifies the result. See [import and recovery](MOBILE_IMPORT.md).

## Metadata Inspector (0.9.2 development)

Android's bounded `EmbeddedMetadata` reader accepts local originals from the queue or active offline store. A viewer request carries only an item ID. The native interceptor checks the paired origin, snapshot, Trash and file, revalidates access on live views and rejects late results. The [inspector](METADATA_INSPECTOR.md) routes explicit catalog changes through the existing inline editing workflow. Import review only modifies editable draft controls.

## Library Insights (0.9.3 development)

The [Insights](LIBRARY_INSIGHTS.md) read model projects only the fields needed to identify groups. The viewer computes counts and preview IDs for one scope at a time. Native history reads completed receipts for the active pairing, without media bytes, server paths or credentials. The storage link reuses the established native view and returns to the current viewer.

## Media Feed (0.9.4 development)

The [feed](MEDIA_FEED.md) takes a snapshot of the active gallery order. It loads a small window through the existing ID lookup and uses the same paired or offline media URLs as the viewer. No new media endpoint, disk cache or import path is involved. Only the current item owns playback. Changing views invalidates pending work. The native Back handler delegates to the open view before exiting the gallery.
