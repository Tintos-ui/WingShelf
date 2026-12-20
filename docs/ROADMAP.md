# Roadmap

WingShelf aims to extend Eagle's desktop library workflows to Android while preserving local-first storage, explicit device authorization and user control.

This roadmap describes proposed development areas rather than committed release dates. For completed work and release history, see the [changelog](../CHANGELOG.md).

## Near-term priorities

- Improve stability, responsiveness and consistency across images, GIFs and videos.
- Refine mobile navigation, metadata editing and synchronization workflows.
- Improve installation, update reliability and user-facing documentation.

## Advanced search and organization

- Multi-tag search with AND/OR filters and consistent live and offline behavior.
- Tag groups and categories.
- Optional local AI-assisted tag suggestions, with user approval before metadata changes.

## Mobile browser integration

- Android share-menu integration and a media import queue.
- Mobile browser extensions that reproduce relevant media-capture and import workflows of Eagle's existing desktop browser extensions.
- Evaluate supported mobile browsers, extension APIs and integration methods.
- Authorized imports into Eagle with preview, deduplication and clear transfer status.

## Mobile plugin ecosystem

- Evaluate compatibility with Eagle's desktop plugin API.
- Develop mobile equivalents of useful Eagle plugins where direct compatibility is not feasible.
- Explore a mobile extension architecture with explicit permissions and documented interfaces.

## Local AI integration

- Integrate local AI models through Ollama.
- Provide an in-app conversational interface with authorized library search tools.
- Explore semantic media search and indexing, preferably processed on the desktop.
- Support optional relevant media in AI-generated responses.
- Maintain explicit data-access permissions and local-first processing.

## Development principles

- Preserve compatibility with existing paired devices and offline libraries where possible.
- Keep library writes explicitly authorized and use documented Eagle interfaces.
- Prioritize security, data integrity and reliable synchronization.
- Validate new functionality on supported desktop and Android environments before release.

## Feedback

Feature proposals and bug reports are welcome through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).
