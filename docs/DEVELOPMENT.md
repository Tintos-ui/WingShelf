# Development, testing and builds

## Requirements

- Git, Node.js 22 or later, Python 3.9+ (local packaging scripts).
- Android: JDK 17, Gradle 8.9, Android Gradle Plugin 8.7.3, SDK Platform 35, Build Tools 35; ZXing Core 3.5.3 (via Gradle).
- Eagle on Windows for actual pairing and library tests; Android 8+ for device testing. Node tests use an isolated demo library.

## Development

`main` is the stable baseline. Create a branch per approved version (e.g. `develop/v0.7.5`). Keep version numbers consistent across the plugin manifest, package.json, interface, and Android versionName/versionCode. Never commit credentials or personal content.

```sh
npm --prefix plugins/mobile-connect test
python scripts/sync_viewer_assets.py --check
```

After changing the web frontend:

```sh
python scripts/sync_viewer_assets.py
python scripts/sync_viewer_assets.py --check
```

## Build the Eagle plugin

```sh
python scripts/package_plugin.py
```

This creates `dist/WingShelf-Connect-v<VERSION>.eagleplugin` from the plugin source, with sorted ZIP entries and fixed timestamps. Tests, private data and build outputs are not bundled. Reproducible packaging preserves the existing relative paths; the original historical ZIP checksum may differ because of metadata.

## Debug and build Android

Open `apps/mobile-viewer` in Android Studio and use the JDK, Gradle and SDK versions above. Alternatively use installed Gradle from that directory:

```sh
gradle :app:assembleDebug
gradle :app:assembleRelease
```

Debug builds cannot update the already installed signed development/release APK. For genuine updates, sign the release APK with the original separate PKCS#12 signing key (zipalign before apksigner, then apksigner verify --print-certs). Never put the key or password in the repository, scripts or shell history; use secure password entry and a separate backup. The standard Gradle release build requires a controlled signing process; automatic release signing has not been configured. The historical project does not include a Gradle wrapper.

## Release workflow

1. Approve scope and develop on a dedicated branch.
2. Run automated tests and asset synchronization; build plugin package and signed APK.
3. Verify artifact signatures and checksums, and test the upgrade path in the available test environment.
4. Integrate into main, tag the version, create a GitHub release and attach signed artifacts. A release is not merely a commit: the update manager needs finished binaries and a verified manifest/signature mechanism.
5. Test actual updates, recovery, pairing, offline data, editing, swipe/zoom, rotation, media, focus and LAN loss on real devices. Ship fixes as patch releases.

Signed update packages are created by `scripts/package_update.py` from the plugin and the verified APK. See [UPDATES](UPDATES.md).

The repository starts with the current clean WingShelf source baseline. Earlier private milestones are described in the root changelog rather than imported as old commits.
