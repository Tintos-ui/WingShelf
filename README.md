# WingShelf

<img src="branding/wingshelf-icon.png" alt="WingShelf — Minimal Eagle" width="72" height="72">

*Your media. Anywhere. An unofficial companion for Eagle.*

A local-first companion for Eagle: an Android app, a Windows desktop plugin and a shared web viewer. Your media library stays on your own PC and on devices to which you deliberately sync it. The software is not an official Eagle product.

**Version:** v0.8.1. For signed downloads, see [Releases](https://github.com/Tintos-ui/WingShelf/releases).

**Local network only.** New WingShelf Connect installs use password protection by default. Local HTTP is not encrypted. Never forward the service port or expose library content to the internet. Use a trusted private network.

| Component | Path | Status |
| --- | --- | --- |
| WingShelf Connect | [plugins/mobile-connect](plugins/mobile-connect/) | Windows plugin, service, read-only browser viewer, opt-in paired-device metadata editing |
| WingShelf | [apps/mobile-viewer](apps/mobile-viewer/) | Android APK, pairing, offline media, video previews and two-way metadata sync |
| Shared web interface | [plugins/mobile-connect/viewer/public](plugins/mobile-connect/viewer/public/) | Canonical frontend; the APK includes a synchronized offline copy |
| Mobile plugins, Firefox extension, AI | [Roadmap](docs/ROADMAP.md) | Planned, not implemented |

## Documentation

- [Installation](docs/INSTALLATION.md)
- [Architecture and privacy](docs/ARCHITECTURE.md)
- [Development, tests and builds](docs/DEVELOPMENT.md)
- [Roadmap](docs/ROADMAP.md)
- [Metadata editing and synchronization](docs/METADATA-SYNC.md)
- [Update manager and acceptance](docs/UPDATES.md)
- [Release process](docs/RELEASES.md) · [Changelog](CHANGELOG.md)

## Developer quick start

Node.js 22+ and Python 3.9+:

```sh
npm --prefix plugins/mobile-connect test
python scripts/sync_viewer_assets.py --check
python scripts/package_plugin.py
```

For Android, see the build guide. Never commit private signing keys, credentials, configuration files or library media. Earlier private milestones are summarized in the changelog. This repository starts from a clean source baseline.

## License and feedback

[MIT License](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Feedback policy](CONTRIBUTING.md). Unofficial and provided as-is; there is no guaranteed support. For security reports, see [Security](SECURITY.md).

## Project workflow

Collect feedback, agree on scope, obtain approval, develop separately from `main`, run automated tests and verify signed artifacts, then release. Hands-on device testing and feedback follow publication; fixes ship as patch releases. Never publish or install from an unfinished branch.
