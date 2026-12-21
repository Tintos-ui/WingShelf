# Roadmap

WingShelf aims to extend Eagle's desktop library workflows to Android while preserving local-first storage, explicit device authorization and user control.

Version ranges indicate planning targets. Release dates and final scope remain open. For completed work, see [project status](PROJECT_STATUS.md) and the [changelog](../CHANGELOG.md). For pending verification, see [known issues](KNOWN_ISSUES.md). Track approved, actionable work through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).

## Near-term priorities

- Complete physical-device acceptance of v0.8.8, especially Tag Manager viewport behavior, Trash listing, desktop restore/removal, keyboard composition and the guided updater from v0.8.7.
- Measure large-library responsiveness before setting performance targets; investigate the known intermittent temporary-gallery test timeout.
- Evaluate CI regression checks and reproducible Android build tooling.
- Improve stability, responsiveness and consistency across images, GIFs and videos.
- Refine mobile navigation, metadata editing and synchronization workflows.
- Improve installation, update reliability and user-facing documentation.

## Organization — v0.8.x

- Shipped in v0.8.4: compound text and metadata search, included/excluded tags, native tag groups, bulk tag editing and saved search profiles.
- Shipped in v0.8.5: separated navigation and search, direct saved searches, tabbed preferences and tag management, previewed multi-tag merging.
- Shipped in **[v0.8.6 — Tag Management & Live Search](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.6)** ([scope](https://github.com/Tintos-ui/WingShelf/issues/2) · [PR](https://github.com/Tintos-ui/WingShelf/pull/5)): live search, case-insensitive tags, an expanded tag manager, merge history and split previews, expandable media folders with root/subfolder creation and editing, and favorite/recent suggestions plus tag copy/paste. Physical-device and real Eagle compatibility checks remain open.
- Shipped in **[v0.8.7 — Library Management & UX](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.7)**: dedicated managers, live folder refresh, Android IME search fix, contextual bulk tag removal, Home shortcut, Remove Download, authorized Move to Trash and guided manual desktop update. Trash listing depends on Eagle API coverage; restore and permanent deletion are not yet exposed in WingShelf.
- Shipped in **[v0.8.8 — Refinement & Bug Fixes](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.8)**: compact direct-tab Tag Manager, fixed-height/scrollable selection controls, visual group editor, contextual tag removal preview, removal of tag favorites, clearer sidebar hierarchy, read-only paged Trash grid based on scoped Eagle metadata. Device acceptance remains pending.
- Future organization improvements: restore/permanent deletion and a fully documented Trash enumeration API if supported by Eagle, optional folder-based auto-tagging, multi-name manual creation and AI-assisted recommendations.
- Explore Eagle Smart Folder integration and saved-search interoperability; saved searches are device-local and do not create Eagle Smart Folders.

## Multi-Library Support & Mobile Media Import — v0.9.0 (planned)

- Combine library selection and Android media import in one feature release; develop and verify the multi-library foundation first.
- A library switcher for independently paired Eagle libraries, with separate offline media, permissions, saved searches, sync settings and pending edits.
- Keep the currently active desktop library authoritative; validate supported live switching and preserve existing pairing/data through migration. Start with offline switching between approved libraries if concurrent live access is unavailable.
- Android share-menu integration and system file/media selection, with a durable import queue, preview, explicit destination library and folder, metadata and source URL retention, duplicate detection, retry and explicit approval before transferring to Eagle.
- Queue imports while offline or while the destination library is inactive; never silently redirect an import to a different library. Verify supported Eagle import APIs and per-library authorization before implementation.
- Future independently managed local WingShelf libraries and other sources are exploratory; no cloud account is required.

## Web Capture & Browser Integration — v0.9.1 (proposed)

- Evaluate a Firefox for Android extension as the preferred first approach, reusing the v0.9.0 import workflow rather than adding a second importer.
- Investigate individual and batch media capture, source URL retention, preview, and a secure handoff to WingShelf or the paired Connect service.
- Compare Android WebExtension API coverage, distribution and permission requirements against an integrated browser or desktop-plugin approach. The browser integration mechanism and site/format coverage remain to be verified.
- Keep the Android share-menu import path available for browsers without compatible extensions.

## Advanced Organization — next feature phase (proposed v0.9.2)

- Audit relevant Eagle Desktop features against current WingShelf coverage and supported APIs before agreeing release scope.
- Evaluate Smart Folders and saved-search interoperability, automatic tag rules, additional tag management, configurable Quick Actions, bulk rename and other high-value organization workflows.
- Prioritize mobile usability and avoid duplicating existing functionality.

## Media tools and mobile plugin ecosystem — later v0.9.x (exploratory)

- Investigate optional reverse image search, duplicate detection, OCR, color search and other useful media tools.
- Evaluate compatibility with Eagle's desktop plugin API and develop original mobile equivalents or supported integrations where direct compatibility is not feasible, respecting licenses.
- Explore a mobile extension architecture with explicit permissions and documented interfaces. Do not promise universal desktop-plugin compatibility.

## Smart Discovery and AI integration — later v0.9.x / v1.0 and beyond (exploratory)

- Explore semantic media search and indexing, preferably processed on the desktop, including reuse of existing indexes where supported.
- Integrate local AI models through Ollama; evaluate optional compatible providers and existing local assistant services.
- Optional AI-assisted tag suggestions and organization, with user approval before metadata changes.
- Provide an in-app conversational interface with authorized library search tools and optional relevant media in AI-generated responses.
- Maintain explicit data-access permissions and local-first processing.

## Development principles

- Preserve compatibility with existing paired devices and offline libraries where possible.
- Keep library writes explicitly authorized and use documented Eagle interfaces.
- Prioritize security, data integrity and reliable synchronization.
- Verify automated tests and available staging checks before shipping; record real desktop/Android acceptance separately under [the release process](RELEASES.md).

## Feedback

Feature proposals and bug reports are welcome through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).
