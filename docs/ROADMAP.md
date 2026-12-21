# Roadmap

WingShelf aims to extend Eagle's desktop library workflows to Android while preserving local-first storage, explicit device authorization and user control.

Version ranges indicate planning targets. Release dates and final scope remain open. For completed work, see [project status](PROJECT_STATUS.md) and the [changelog](../CHANGELOG.md). For pending verification, see [known issues](KNOWN_ISSUES.md). Track approved, actionable work through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).

## Near-term priorities

- Continue physical-device acceptance of v0.8.5 and prioritize reproducible findings alongside v0.8.6 planning.
- Measure large-library responsiveness before setting performance targets; investigate the known intermittent temporary-gallery test timeout.
- Evaluate CI regression checks and reproducible Android build tooling.
- Improve stability, responsiveness and consistency across images, GIFs and videos.
- Refine mobile navigation, metadata editing and synchronization workflows.
- Improve installation, update reliability and user-facing documentation.

## Organization — v0.8.x

- Shipped in v0.8.4: compound text and metadata search, included/excluded tags, native tag groups, bulk tag editing and saved search profiles.
- Shipped in v0.8.5: separated navigation and search, direct saved searches, tabbed preferences and tag management, previewed multi-tag merging.
- [v0.8.6 working list](https://github.com/Tintos-ui/WingShelf/issues/2) covers visible results while typing, consistent case-insensitive tag matching, an Eagle-inspired tag manager, splitting merged tags and creating and editing media folders. Review each workflow separately and measure responsiveness on large libraries.
- Explore Eagle Smart Folder integration and saved-search interoperability; saved searches are device-local and do not create Eagle Smart Folders.

## Media import — v0.9.x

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
