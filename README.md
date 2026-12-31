<div align="center">

# WingShelf

<img src="branding/marketing/hero.webp" alt="WingShelf — Give your Eagle wings. Your Eagle library on Android." width="100%">

[Download WingShelf](https://github.com/Tintos-ui/WingShelf/releases) · [Installation guide](docs/INSTALLATION.md) · [Roadmap](docs/ROADMAP.md) · [Feedback](https://github.com/Tintos-ui/WingShelf/issues)

![Android 8+](https://img.shields.io/badge/Android-8%2B-3DDC84)
![Windows](https://img.shields.io/badge/Desktop-Windows-0078D4)
![License MIT](https://img.shields.io/badge/License-MIT-blue)
![Local first](https://img.shields.io/badge/Local-first-64748b)
![AI developed](https://img.shields.io/badge/Code-100%25_AI--developed-7c3aed)

</div>

## Welcome to WingShelf

Love organizing your visual collection in Eagle, but wish you could take it with you on your phone? WingShelf brings your existing Eagle library to Android without requiring a cloud account or uploading your collection to a third-party service.

Browse your favorite images, GIFs and videos, explore folders and tags, save media for offline viewing, and even edit supported metadata from your phone. You can also start a collection entirely on the phone.

WingShelf is an independent, unofficial companion for [Eagle](https://eagle.cool/), with an Android app and an optional Windows plugin in the Beta.

**[v0.10.21 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.21)** · [Create an on-device library](docs/LOCAL_LIBRARIES.md), [compare an Eagle folder](docs/LIBRARY_LINKS.md), [capture media from the browser](docs/WEB_CAPTURE.md) or [export frames and GIFs](docs/VIDEO_TOOLS.md). Play local music in [Media Feed](docs/MEDIA_FEED.md) or [organize new imports](docs/ORGANIZATION_TOOLS.md).

Back up your libraries before upgrading. See the [migration guide](docs/LOCAL_LIBRARIES.md#upgrading-from-a-paired-library) and [media diagnostics](docs/MEDIA_HEALTH.md). Update WingShelf Connect as well if you use Eagle. Stable stays on v0.8.11.

**Experimental imports** · Keep the target library open on the desktop until the transfer finishes. Test with a disposable library first. [Real Eagle acceptance](https://github.com/Tintos-ui/WingShelf/issues/15) is pending.

## WingShelf for Android

![WingShelf Android app showcase: gallery, folders and tags, and media wall](branding/marketing/android-showcase.webp)

*Product illustration based on real app screens with neutral demo media.*

## Features

| Feature | What you can do |
| --- | --- |
| Mobile gallery | Browse a responsive masonry gallery with adjustable layout, sorting, filters and shuffle. |
| Images, GIFs & videos | Enjoy animated media, video previews and configurable playback. |
| Immersive viewing | Swipe between media, pinch to zoom and switch between Fit and Fill. |
| Media wall | Open directly from selection actions; view multiple media items with adjustable columns and fullscreen controls. |
| On-device libraries (Beta) | [Create independent collections](docs/LOCAL_LIBRARIES.md), import originals and restore ZIP backups into new libraries. |
| Eagle links (Beta) | [Compare a folder](docs/LIBRARY_LINKS.md), pick transfers in either direction and resolve conflicts by field. |
| Browser and video tools (Beta) | [Capture HTTPS media](docs/WEB_CAPTURE.md) or [save video frames and GIFs](docs/VIDEO_TOOLS.md). |
| Multiple libraries (Beta) | [Pair more than one library](docs/MULTI_LIBRARY.md) and switch between authorized live collections and independent offline copies. |
| Manual sync and import (Beta) | [Sync approved imports](docs/MOBILE_IMPORT.md), edits and offline selections from the gallery. |
| Metadata Inspector (Beta) | [Compare file and catalog values](docs/METADATA_INSPECTOR.md) and select individual fields to apply. |
| Library Insights (Beta) | [Review organization](docs/LIBRARY_INSIGHTS.md), inspect duplicates, save dynamic collections and edit local selections in bulk. |
| Media Feed (Beta) | [Scroll vertically](docs/MEDIA_FEED.md), tap to reveal controls and pin them or let them fade after 2.5 seconds. |
| Library navigation | Browse expandable media folders, Tag Groups, offline, untagged and uncategorized media, customizable shortcuts and pinned Quick Access. Tap the WingShelf logo to reset to All Media. |
| Folder Manager | Browse the folder hierarchy, see media counts, create root or nested folders and edit names and descriptions when authorized; choose local folder colors/icons. |
| Live & advanced search | See text results as you type, including Android keyboard composition; combine case-insensitive tag filters (AND/OR/NOT), media type, rating, size, dates, file format, orientation, dimensions and offline availability. |
| Saved searches | Save, reuse, rename and pin filter + sort profiles on your device; optionally keep recent completed searches. |
| Tag organization | Compact Tag Manager with direct All Tags, Groups and Ungrouped tabs, selection actions, visual group colors, and Merge History. Rename, preview merges/splits, and remove selected tags from matching active media with explicit confirmation. |
| Device preferences | Six settings categories: Navigation, Appearance, Media viewer, Playback, Interaction and Privacy, with per-category resets, landscape layout, startup view, haptics and keep-awake. |
| Custom collections | Long-press to select, use compact contextual actions, reorder locally and open temporary galleries. |
| Offline library | Save selected media or folders to your device. Remove Download retains the desktop item and excludes individual downloads from automatic sync; review and allow excluded media or folders individually in Sync. |
| Trash | Independent Android Trash with locally secured media, thumbnails and playback. Search, filter and sort deleted media, restore to both connected All Media and offline library, or independently delete/empty the local Trash. Authorized connected moves also request Eagle Trash; desktop restore/deletion are separate. Persistent exclusions prevent unwanted redownload. |
| Storage overview | Inspect offline media, Trash, temporary cache, update files and other app data; clear temporary previews without deleting originals. |
| Metadata editing | Edit names, descriptions, tags, ratings, source links and folder assignments when authorized. Remove only assigned tags with selection-specific counts; use recent tag suggestions and copy/paste tags additively or by explicit replacement on one or multiple items. |
| Two-way metadata sync | Queue offline edits, synchronize on reconnect and review conflicting changes. |
| Device pairing | Connect using a one-time QR code and manage authorized devices from Eagle. |
| Software updates | Check for signed Stable or opt-in Beta releases; guided desktop installation waits for a manual Eagle exit and restart. |

## How it works

![WingShelf Connect plugin overview: local network access, paired devices and software updates](branding/marketing/connect-showcase.webp)

*WingShelf Connect — the Windows plugin that links your Eagle library to Android.*

| WingShelf Connect | WingShelf for Android |
| --- | --- |
| Installs directly into Eagle on Windows. | Installs as an Android APK. |
| Connects your active Eagle library to paired devices over your private network. | Provides mobile browsing, offline storage and supported metadata editing. |
| Manages device authorization and optional editing permissions. | Connects by QR code and keeps selected media available offline. |

No standalone browser login is required or supported in the current production service.

## Getting started

**Android only (Beta)** · Install the [signed APK](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.21) on Android 8 or newer and choose **Create library → Create on this device → Add media**. Export a ZIP backup before clearing app data or uninstalling.

**Optional Eagle connection** · Use Eagle on Windows, Node.js 22+, Android 8 or newer and a trusted private local network.

1. Download the signed plugin and Android APK from [GitHub Releases](https://github.com/Tintos-ui/WingShelf/releases).
2. Install the .eagleplugin file in Eagle and start WingShelf Connect.
3. Install the APK on your Android device.
4. Open **Devices → Pair device** in WingShelf Connect and scan the one-time QR code with the app.
5. Open your library and start exploring. Save your favorite media for offline access whenever you need it.

See the [complete installation guide](docs/INSTALLATION.md) for network setup, upgrades and troubleshooting.

## Your library stays yours

WingShelf is local-first. Your media stays on your PC and on devices to which you deliberately sync it. GitHub hosts software updates, not your personal media.

- Only paired Android devices can access the production service.
- Metadata editing is disabled by default and requires explicit per-library authorization.
- Local HTTP is not encrypted. Use a trusted private network; never forward the service port, use public tunnels or expose the service to the internet.
- Metadata synchronization is separate from media downloads; automatic metadata sync runs while the app is in the foreground.

Read more about [architecture and privacy](docs/ARCHITECTURE.md) and [metadata synchronization](docs/METADATA-SYNC.md).

## What's next?

**Latest stable release: [v0.8.11 — Trash & Storage Management](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.11).** Restore to connected All Media and the offline library, search and filter the local Trash, review individual download exclusions, and inspect device storage with safe temporary preview clearing. All 216 [automated release checks](https://github.com/Tintos-ui/WingShelf/actions/runs/50942991739) passed; real Eagle/Android acceptance is pending.

WingShelf is actively evolving. The current Beta adds local library migration and native video playback. Planned areas include mobile plugins, Smart Folder interoperability and local AI integration. These are roadmap ideas, not currently available features.

Explore the [roadmap](docs/ROADMAP.md) or share your ideas through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).

## Releases and feedback

The current stable version is **v0.8.11**. Visit [Releases](https://github.com/Tintos-ui/WingShelf/releases) for signed downloads and the [changelog](CHANGELOG.md) for version history.

Found a bug or have an idea? Feedback from Eagle users is welcome. Please include your app and plugin versions, device details and steps to reproduce when reporting a problem. Avoid sharing private library content, credentials or pairing codes.

## Documentation

- [Installation](docs/INSTALLATION.md)
- [Architecture and privacy](docs/ARCHITECTURE.md)
- [Current project status](docs/PROJECT_STATUS.md) and [known issues](docs/KNOWN_ISSUES.md)
- [Development, tests and builds](docs/DEVELOPMENT.md)
- [Metadata editing and synchronization](docs/METADATA-SYNC.md)
- [Update manager and acceptance](docs/UPDATES.md)
- [Release process](docs/RELEASES.md)
- [Roadmap](docs/ROADMAP.md)

## AI-driven development

WingShelf is a **100% AI-developed software project**, with human-led product direction, requirements, testing and release decisions. AI is used to implement the software and support documentation and maintenance.

**Development platform:** OpenAI ChatGPT & Codex.

**Development approach:** Human-directed, AI-engineered.

## For developers

Start with [the repository guide](AGENTS.md), [engineering requirements](docs/REQUIREMENTS.md) and [decisions](docs/DECISIONS.md). The [handover workflow](docs/HANDOVER.md) explains how development sessions use the current repository and report completed work.

| Component | Source |
| --- | --- |
| WingShelf Connect | [plugins/mobile-connect](plugins/mobile-connect/) |
| Android app | [apps/mobile-viewer](apps/mobile-viewer/) |
| Shared Android viewer interface | [plugins/mobile-connect/viewer/public](plugins/mobile-connect/viewer/public/) |

Node.js 22+ and Python 3.9+:

```sh
npm --prefix plugins/mobile-connect test
python scripts/sync_viewer_assets.py --check
python scripts/package_plugin.py
```

For Android builds, see the [development guide](docs/DEVELOPMENT.md). Never commit private signing keys, credentials, configuration files or library media. Earlier private milestones are summarized in the changelog; this repository starts from a clean source baseline.

Project workflow: collect feedback, confirm scope under the [maintainer policy](docs/DECISIONS.md#maintainer-policy), develop separately from `main`, run automated tests and verify signed artifacts, then release. Hands-on device testing and feedback follow publication; fixes ship as patch releases. Never publish or install from an unfinished branch.

## License

WingShelf is released under the [MIT License](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md), the [feedback policy](CONTRIBUTING.md) and [security reporting](SECURITY.md).

WingShelf is not an official Eagle product and is provided as-is, without guaranteed support.

---

<div align="center">

**WingShelf — Give your Eagle wings.**

</div>
