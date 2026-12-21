# Releases

The project begins its Git history with the current WingShelf source baseline. Earlier private development milestones are described in the [changelog](../CHANGELOG.md); their historic source archives are not distributed as part of this repository.

## Release conventions

- Each completed release has a version, Git tag (`vX.Y.Z`) and concise English release notes.
- Attach the signed APK, desktop plugin, signed update package, standalone signed manifest and checksums using the exact names in UPDATES.md. Source versions and installable artifacts are separate. Stable uses a normal GitHub release; Beta uses the prerelease flag and a unique newer numeric version and version code.
- Keep package identity, signatures and compatibility checks intact when shipping an upgrade.
- Never commit library media, private signing keys, credentials, personal configuration or production data.
- Publish completed, automatically tested versions directly after verifying signed artifacts. Hands-on device testing and community feedback follow publication; ship fixes as patch releases. Keep a verified durable private signing-key backup. See CONTRIBUTING.md for feedback.

See the [development guide](DEVELOPMENT.md) and [update guide](UPDATES.md).

## Release documentation checklist

For each published version, update the README feature table and current version, CHANGELOG, ROADMAP, installation/synchronization notes as applicable, and in-app release notes. Keep the GitHub release assets, signed update manifest and checksums aligned with the published commit.
