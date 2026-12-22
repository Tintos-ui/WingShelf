# Roadmap

WingShelf aims to extend Eagle's desktop library workflows to Android while preserving local-first storage, explicit device authorization and user control.

Version ranges indicate planning targets. Release dates and final scope remain open. For completed work, see [project status](PROJECT_STATUS.md) and the [changelog](../CHANGELOG.md). For pending verification, see [known issues](KNOWN_ISSUES.md). Track approved, actionable work through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).

## Near-term priorities

- Complete physical-device acceptance of v0.8.11, especially connected Restore, local Trash controls and playback, reconnect exclusions, storage accounting and safe preview clearing.
- Measure large-library responsiveness before setting performance targets; investigate the known intermittent temporary-gallery test timeout.
- Extend [Test Lab](TEST_LAB.md) coverage with each feature and calibrate performance thresholds from repeated runs.
- Improve stability, responsiveness and consistency across images, GIFs and videos.
- Refine mobile navigation, metadata editing and synchronization workflows.
- Improve installation, update reliability and user-facing documentation.

## Organization — v0.8.x

- Shipped in v0.8.4: compound text and metadata search, included/excluded tags, native tag groups, bulk tag editing and saved search profiles.
- Shipped in v0.8.5: separated navigation and search, direct saved searches, tabbed preferences and tag management, previewed multi-tag merging.
- Shipped in **[v0.8.6 — Tag Management & Live Search](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.6)** ([scope](https://github.com/Tintos-ui/WingShelf/issues/2) · [PR](https://github.com/Tintos-ui/WingShelf/pull/5)): live search, case-insensitive tags, an expanded tag manager, merge history and split previews, expandable media folders with root/subfolder creation and editing, and favorite/recent suggestions plus tag copy/paste. Physical-device and real Eagle compatibility checks remain open.
- Shipped in **[v0.8.7 — Library Management & UX](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.7)**: dedicated managers, live folder refresh, Android IME search fix, contextual bulk tag removal, Home shortcut, Remove Download, authorized Move to Trash and guided manual desktop update. Trash listing depends on Eagle API coverage; restore and permanent deletion are not yet exposed in WingShelf.
- Shipped in **[v0.8.8 — Refinement & Bug Fixes](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.8)**: compact direct-tab Tag Manager, fixed-height/scrollable selection controls, visual group editor, contextual tag removal preview, removal of tag favorites, clearer sidebar hierarchy, read-only paged Trash grid based on scoped Eagle metadata. Device acceptance remains pending.
- Shipped in **[v0.8.9 — Refinement & Quality of Life](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.9)**: compact selection, collapsible advanced filters (format, orientation, minimum width/height), uncategorized media, explicit recent searches and pinned saved searches, per-library local folder appearance/pins, configurable sidebar, startup view, orientation-specific columns, scroll toolbar and optional Android haptics/keep-awake. [Trash preview/playback reliability](https://github.com/Tintos-ui/WingShelf/issues/9), shared viewer and scoped read-only media access. Investigate supported restore/permanent-delete operations before exposing controls; no auto-purge.
- Shipped in **[v0.8.10 — Independent Trash & Navigation](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.10)**: independent local Android Trash (move, preview/playback, restore, permanent delete and durable sync exclusions), authorized connected moves to Eagle Trash, six settings categories and primary selection Media Wall access. Full Test Lab and signed-asset checks passed; physical acceptance remains pending.
- Shipped in **[v0.8.11 — Trash & Storage Management](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.11)**: connected All Media restored-local overlay, Trash search/type filters/sorting/direct restoration, download exclusion management, storage overview and preview clearing. All 216 automated checklist entries and signed asset verification passed; physical acceptance remains pending.
- Future organization improvements: review similar-tag suggestions with explicit merge confirmation; extend metadata filters (unrated, missing description/source, recently edited, locally restored, not downloaded); optional synchronized Eagle restore/permanent deletion and a fully documented Trash enumeration API if supported by Eagle, optional folder-based auto-tagging, multi-name manual creation and AI-assisted recommendations.
- Explore Android native media sharing/export with explicit destinations and protected-content checks. Explore Eagle Smart Folder integration and saved-search interoperability; saved searches are device-local and do not create Eagle Smart Folders.

## Multi-Library Support — v0.9.0 (planned)

- A library switcher for independently paired Eagle libraries, with separate offline media, permissions, saved searches, sync settings and pending edits.
- Keep the currently active desktop library authoritative; validate supported live switching and preserve existing pairing/data through migration. Start with offline switching between approved libraries if concurrent live access is unavailable.
- Future independently managed local WingShelf libraries and other sources are exploratory; no cloud account is required.

## Media import — v0.9.x and beyond

- First proposed slice: Android share-menu integration and a media import queue with preview, destination permissions, source URL retention, duplicate detection, retry and explicit approval before transferring to Eagle.
- Mobile browser extensions that reproduce relevant media-capture and import workflows of Eagle's existing desktop browser extensions.
- Evaluate supported mobile browsers, extension APIs and integration methods.
- Investigate optional reverse image search and mobile capture tools.
- Authorized imports into Eagle with preview, deduplication and clear transfer status.

## Mobile plugin ecosystem

- Evaluate compatibility with Eagle's desktop plugin API.
- Develop mobile equivalents of useful Eagle plugins where direct compatibility is not feasible.
- Explore a mobile extension architecture with explicit permissions and documented interfaces.

## Local AI integration — v1.0 and beyond

- Integrate local AI models through Ollama.
- Optional AI-assisted tag suggestions and organization, with user approval before metadata changes.
- Provide an in-app conversational interface with authorized library search tools.
- Explore semantic media search and indexing, preferably processed on the desktop.
- Support optional relevant media in AI-generated responses.
- Maintain explicit data-access permissions and local-first processing.

## Development principles

- Preserve compatibility with existing paired devices and offline libraries where possible.
- Keep library writes explicitly authorized and use documented Eagle interfaces.
- Prioritize security, data integrity and reliable synchronization.
- Verify automated tests and available staging checks before shipping; record real desktop/Android acceptance separately under [the release process](RELEASES.md).

## Feedback

Feature proposals and bug reports are welcome through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).
