# Releases

The project begins its Git history with the current WingShelf source baseline. Earlier private development milestones are described in the [changelog](../CHANGELOG.md); their historic source archives are not distributed as part of this repository.

## Release conventions

- Each approved release has a version, Git tag (`vX.Y.Z`) and concise English release notes.
- Attach the signed APK, desktop plugin, signed update package, standalone signed manifest and checksums using the exact names in UPDATES.md. Source versions and installable artifacts are separate. Stable uses a normal GitHub release; Beta uses the prerelease flag and a unique newer numeric version and version code.
- Keep package identity, signatures and compatibility checks intact when shipping an upgrade.
- Never commit library media, private signing keys, credentials, personal configuration or production data.
- The first public release requires separate acceptance and a verified durable private signing-key backup. Issues and Discussions should be enabled for feedback after explicit release approval; see CONTRIBUTING.md. The initial source baseline is not itself a published release.

See the [development guide](DEVELOPMENT.md) and [update guide](UPDATES.md).
