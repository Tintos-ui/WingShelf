# Roadmap

WingShelf aims to extend Eagle's desktop library workflows to Android while preserving local-first storage, explicit device authorization and user control.

This roadmap describes proposed development areas rather than committed release dates or version numbers. For completed work, see [project status](PROJECT_STATUS.md) and the [changelog](../CHANGELOG.md). For pending verification, see [known issues](KNOWN_ISSUES.md). Track approved, actionable work through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).

## Near-term priorities

- Finish physical-device acceptance of the current stable release and triage reproducible findings before choosing the next release scope.
- Measure large-library responsiveness before setting performance targets; investigate the known intermittent temporary-gallery test timeout.
- Evaluate CI regression checks and reproducible Android build tooling.
- Improve stability, responsiveness and consistency across images, GIFs and videos.
- Refine mobile navigation, metadata editing and synchronization workflows.
- Improve installation, update reliability and user-facing documentation.

## Organization — v0.8.x

- Shipped in v0.8.4: compound text and metadata search, included/excluded tags, native tag groups, bulk tag editing and saved search profiles.
- Shipped in v0.8.5: separated navigation and search, direct saved searches, tabbed preferences and tag management, previewed multi-tag merging.
- Next: performance on large libraries and focused bug fixes based on feedback.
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
