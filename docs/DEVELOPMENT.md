# Development, testing and builds

See [quality review and lint](QUALITY.md) and the [Linux build and verification guide](REPRODUCE.md).

## Requirements

- Git, Node.js 22 or later, Python 3.9+ (local packaging scripts).
- Android: JDK 17, Gradle 8.9, Android Gradle Plugin 8.7.3, SDK Platform 35, Build Tools 35; ZXing Core 3.5.3 (via Gradle).
- Eagle on Windows for actual pairing and library tests; Android 8+ for device testing. Node tests use an isolated demo library.

## Development

`main` is the stable baseline, including documentation-only updates. Check [the repository guide](../AGENTS.md), [project status](PROJECT_STATUS.md), current issues and release tag. Create a dedicated branch for each approved version (e.g. `develop/vX.Y.Z`) or documentation-only task (e.g. `docs/knowledge-base`). Keep software version numbers consistent across the plugin manifest, package.json, interface, and Android versionName/versionCode; leave them unchanged for docs-only work. Never commit credentials or personal content.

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

GitHub Actions uses [Google's Maven Central mirror](https://cloud.google.com/docs/buildpacks/java#google_cloud_hosted_maven_central_mirror) before direct Central access to reduce transient HTTP 429 errors on shared runners. The archived v0.8.11 debug fixture receives the mirror through a CI-only Gradle init script. Source, version pins and verification checks are unchanged.

Open `apps/mobile-viewer` in Android Studio and use the JDK, Gradle and SDK versions above. Alternatively use installed Gradle from that directory:

```sh
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

Debug builds cannot update the already installed signed development/release APK. For genuine updates, sign the release APK with the original separate PKCS#12 signing key (zipalign before apksigner, then apksigner verify --print-certs). Never put the key or password in the repository, scripts or shell history; use secure password entry and a separate backup. The standard Gradle release build requires a controlled signing process; automatic release signing has not been configured. The committed Gradle 8.9 wrapper verifies its distribution checksum. Use `gradlew.bat` on Windows.

## Release workflow

1. Confirm scope under the [maintainer policy](DECISIONS.md#maintainer-policy) and develop on a dedicated branch.
2. Add the version plan and new tests. Require the complete [Test Lab](TEST_LAB.md) workflow and reviewed evidence on the candidate commit before handover. Build the final plugin package and signed APK separately.
3. Review the integration commit on `release/beta` for Beta or `main` for Stable. If integration changes the SHA, rerun and review the complete workflow and rebuild the assets from that commit.
4. Follow the [release procedure](RELEASES.md) to verify all five assets and confirm channel authorization. Tag only the verified commit and attach those assets to a GitHub prerelease for Beta or a regular release for Stable.
5. Test actual updates, recovery, pairing, offline data, editing, swipe/zoom, rotation, media, focus and LAN loss on real devices. Ship fixes as patch releases.

Signed update packages are created by `scripts/package_update.py` from the plugin and the verified APK. See [UPDATES](UPDATES.md).

## Verification and documentation

Record the test environment, precise commands and results, including failures and untested behavior. Real Android and Windows/Eagle acceptance is separate from simulated or browser tests. Use the [known issues and acceptance checklist](KNOWN_ISSUES.md) and relevant subsystem guides. See [WingShelf Test Lab](TEST_LAB.md) for the CI workflow, release checklist and exact verification boundaries. Do not imply that hosted or local builds have been run unless they actually have.

After an approved change, review the diff, update only affected project documents and preserve a short [handover](HANDOVER.md). Documentation-only changes do not require new signed binaries or a version bump. The [release process](RELEASES.md) applies when software is shipped.

The repository starts with the current clean WingShelf source baseline. Earlier private milestones are described in the root changelog rather than imported as old commits.
