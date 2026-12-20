# Architecture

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
- `apps/mobile-viewer/`: Gradle/Java project (formerly the android/ subdirectory). Android WebView uses the live interface or local assets for offline access.
- The canonical web assets live in `plugins/mobile-connect/viewer/public/`. Use `scripts/sync_viewer_assets.py` to copy them into the APK assets. There is no second independently maintained web viewer.
- New plugins will have their own directories under `plugins/`, browser extensions under `extensions/`. Extract shared packages only when needed to preserve the installable plugin layout.

## Local data and GitHub

GitHub is intended for source code, tests with demo media, documentation and eventually signed release packages. Library contents, tags, descriptions, databases and AI conversations are not synced to GitHub. LAN endpoints remain local; HTTP on the trusted home network is not encrypted with TLS. Since v0.8.2 the production service requires a paired device credential for all catalog, media and shared frontend assets. Legacy browser sign-in and anonymous access are retired, even for migrated test-mode settings. Pairing and local network settings are preserved.

GitHub credentials belong only on the authorized development or desktop device. Private desktop release downloads may use a minimally privileged read token. Public update checks on both components need no credentials. Android also retains the paired-desktop fallback. Keep the APK signing key and password backed up separately; a new key would prevent compatible APK updates. Never publish the key, even in a private repository or changelog.

## Update manager

The desktop imports a local package or downloads a signed GitHub release over HTTPS. Before installation it validates a trusted signature and checksums, product identity, version and compatibility. It stages the update and backs up the old desktop installation. Android can receive the update directly from GitHub or the paired desktop, verifies the APK, and uses the system package installer with user confirmation. Update artifacts are not distributed from development branches.

Stable and opt-in Beta checks are independent of library connections and throttled. Downloads and installations are user-initiated. GitHub release availability is separate from the desktop connection.

## Metadata synchronization (v0.8.0)

See [Metadata editing and synchronization](METADATA-SYNC.md). The native Android journal is independent of the media snapshot. The service validates native bearer authentication, library scope, visibility and the field allowlist before requesting a serialized native plugin save over private parent/child IPC. Eagle itself saves changes using its Item API. No standalone browser access is exposed.
