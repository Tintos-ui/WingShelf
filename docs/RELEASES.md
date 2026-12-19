# Releases

The project begins its Git history with the current WingShelf source baseline. Earlier private development milestones are described in the [changelog](../CHANGELOG.md); their historic source archives are not distributed as part of this repository.

## Release conventions

- Each approved release has a version, Git tag (`vX.Y.Z`) and concise English release notes.
- Release attachments may include the signed Android APK, desktop plugin and signed update package. Source versions and installable artifacts are separate.
- Keep package identity, signatures and compatibility checks intact when shipping an upgrade.
- Never commit library media, private signing keys, credentials, personal configuration or production data.
- The first public release requires separate acceptance. The initial source baseline is not itself a published release.

See the [development guide](DEVELOPMENT.md) and [update guide](UPDATES.md).
