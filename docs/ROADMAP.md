# Roadmap

WingShelf aims to extend Eagle's desktop library workflows to Android while preserving local-first storage, explicit device authorization and user control.

Version ranges indicate planning targets. Release dates and final scope remain open. For completed work, see [project status](PROJECT_STATUS.md) and the [changelog](../CHANGELOG.md). For pending verification, see [known issues](KNOWN_ISSUES.md). Track approved, actionable work through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).

## Current priorities

Follow the [maintainer policy](DECISIONS.md#maintainer-policy). The historical version sections below preserve design context. Check the active Beta and open issues before selecting work. Group related changes for testing and report completed milestones, material risks and blockers.

1. **Reliability.** Prioritize data loss, pairing, offline recovery and playback regressions. Retest [real Eagle imports](https://github.com/Tintos-ui/WingShelf/issues/15) independently. Review security boundaries and compare catalog latency, peak memory and media responsiveness against the recorded baseline.
2. **Compare and organize.** Extend Media Wall with a two-image wipe. Evaluate a local histogram on a bounded preview. Reuse the inspector for metadata and saved searches for [shape and tag filters](https://en.eagle.cool/blog/post/how-to-search-for-files-in-eagle). Check live and offline query compatibility before adding ratio presets.
3. **Mobile workflows.** Revisit capture handoff, precise GIF selection, storyboard exports, annotations and playlist recovery using device feedback. Consolidate duplicate actions and preserve accessible alternatives. Measure resize quality, time and memory before offering larger exports.
4. **Optional local AI, last.** Keep model discovery, reviewed suggestions and chat isolated behind the existing paired library boundary. Use synthetic fixtures for authorization, cancellation and offline tests. Require a separate review before changing privacy or network boundaries.

Use the [Eagle comparison and analysis guide](https://en.eagle.cool/support/article/how-to-compare-photos-and-view-detailed-information-in-eagle) to research Image Comparison Tool, Histogram and Exif Metadata. Check current plugin popularity, licensing, permissions and mobile relevance before adoption. Compare each user task with shipped features first. Implement original mobile workflows through supported interfaces. Do not copy third-party code, artwork or branding without rights.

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

## v0.9.x — approved Beta development sequence

The maintainer approved the following ordered scope for autonomous development and Beta publication. This is a plan, not an implementation or release claim. Each milestone is cumulative and must have its own feature-specific evidence. v0.8.11 remains the verified Stable baseline until a separately approved Stable release.

| Milestone | Scope | Release gate |
| --- | --- | --- |
| v0.9.0 | Multi-Library Support | Isolation and migration verified |
| v0.9.1 | Mobile Media Import | Authorized end-to-end import verified |
| v0.9.2 | Metadata Inspector | Read-only extraction and explicit mapping verified |
| v0.9.3 | Library Insights & Organization | Scoped, accurate analysis and previews verified |
| v0.9.4 | Media Feed (optional) | Previous milestones verified; playback and navigation tested |

### v0.9.0 — Multi-Library Support

- Add a library selector at the top of the existing navigation and a compact Manage Libraries destination. Show a recognizable library name, the selected library, Live/Offline/Unavailable state and the last successful sync when known. Reuse the existing pairing flow for adding a library. Allow a local display-name override; never rename the actual Eagle library as a side effect.
- Support independent authorized pairings for previously paired Eagle libraries, including separate desktop endpoints where available. Bind each to a verified library identity rather than a display name or IP address. Connect serves only the active authorized Eagle library. If it is inactive, allow its available offline data; do not silently switch Eagle, expose another library or treat an unavailable catalog as empty.
- Scope catalog, files, downloads, Trash, tombstones, restored-local overlay, exclusions, folder/tag organization, pinned searches, history, sync rules, permissions and durable pending edits to the correct library. Retain appropriate app-wide display/playback/update preferences. Avoid global item-ID assumptions, including where two libraries have identical IDs.
- Migrate the current single pairing and its existing data in place, without forced re-pairing, implicit deletion or clearing the old data before validation. Migration must be restart-safe and must not silently reset settings, journals or offline media.
- On a library switch, complete or safely suspend in-flight operations, clear stale UI state and reject late results from the old scope. Retain pending work for its original library. Resume writes only with the matching active, authorized library. Confirm any connection removal, preserving retained data unless the user separately confirms its deletion.
- **Acceptance:** upgrade a populated v0.8.11 fixture; add two libraries with overlapping item IDs, switch connected/offline and restart; confirm correct names, media, favorites, Trash, restored items, exclusions and pending journal. Test revoked/protected scope, inactive remote library, interrupted migration, switch during sync and stale responses. No cross-library read or mutation. Verify on both emulator profiles; real Eagle switching remains a targeted physical check.

### v0.9.1 — Mobile Media Import

- Add an Import entry and support Android Share and the system document/media picker for supported images, GIFs and videos, including multiple selections where supported. Obtain media through authorized content URIs; stage private durable copies without altering or deleting the originals. Do not fetch arbitrary shared web pages or introduce a browser extension in this release.
- Present a review queue with thumbnails or format-appropriate fallback, filename, size, source URL when provided, target library and existing authorized folder, optional editable supported metadata and clear progress/state. Require explicit destination selection and confirmation before transferring. Offline imports remain queued for that exact destination.
- Detect exact duplicates within staged/known local data; check the target library when a supported reliable lookup is available. Label the limits of duplicate detection rather than claiming universal deduplication. Never silently discard, overwrite or silently redirect an import.
- Use only verified, documented Eagle import operations through an authenticated, library-scoped native bridge. Check destination identity, folder protection, permissions and supported format before transfer. Use bounded streaming, safe filenames, file/storage checks, cancellation, progress, durable retry and a verified result. An ambiguous acknowledgement requires reconciliation before retry; do not create duplicate items blindly.
- **Acceptance:** share/pick supported files, queue offline, restart, change libraries, restore connectivity, confirm/deny an import, cancel and retry a failed or uncertain transfer. Reject revoked/protected or wrong-library destinations, malformed input, unsupported formats and insufficient storage. Verify exact duplicate behavior and original preservation. Test Connect and Android end to end using disposable fixtures. The real Eagle API must be supported; if a safe end-to-end import cannot be demonstrated, do not mark this milestone complete or publish it as such.

### v0.9.2 — Metadata Inspector

- Extend the existing media Info view with a read-only Metadata section and reuse it in the import review. Show available embedded EXIF, IPTC, XMP and platform-supported video/container properties: technical dimensions, duration/format, dates, title, description, creator, keywords and source reference where present. Display field provenance and distinguish Eagle catalog metadata, file metadata and user-entered values.
- Process supported local/queued files on-device or use existing authenticated scoped media access. Avoid unrequested original downloads or external services. Make absent, unsupported, malformed or unavailable values explicit. Bound parser work and memory. Preserve original bytes and metadata.
- Allow field-by-field preview and optional mapping to supported Eagle metadata fields only through the existing authorized editing/confirmation workflow. Preserve existing nonempty values by default; no automatic overwrite, assignment or external enrichment. Do not treat unsupported creator/date fields as writable. Location data stays local; exclude location from automatic mapping and hide sensitive values by default.
- **Acceptance:** fixtures containing representative EXIF/IPTC/XMP, GIF and video, including missing/malformed metadata; compare expected values/provenance, assert original preservation and no unauthorized mutation. Test selection, cancellation, existing-value conflict and pending edit retention. Unsupported formats must fail gracefully.

### v0.9.3 — Library Insights & Organization

- Add a read-only Library Insights destination using the established dark navigation and card/list style. Show the selected library and whether statistics represent the entire authorized live catalog or the downloaded offline subset; unknown values are not zero.
- Provide totals by supported media type/format, accurate local storage using the existing Storage Overview accounting, tag/folder summaries, untagged and uncategorized counts, and per-library import history. Reuse existing filters and gallery destinations where possible so a statistic can lead to its matching media. Avoid duplicate storage UI and do not infer inaccessible/protected data.
- Offer deterministic, preview-only organization suggestions (e.g. missing tags, folder association or source/description), showing the basis and affected visible items. No background bulk changes, automatic tag assignment, auto-merge, external lookup, AI or undocumented Smart Folder writes in this phase.
- **Acceptance:** compare counts against known live and offline fixtures, including an empty library, nested folders, restricted data and overlapping IDs. Verify import history and scope after library switches/restart, correct filtering, absence of writes, and bounded performance on the large-library fixture.

### v0.9.4 — Media Feed (optional)

- Add an explicit alternative view mode, not a replacement for the existing gallery, focus viewer or Media Wall. Use a vertical feed with continuous scroll and optional full-screen snapping, retaining the current library, folder, filters, sort/shuffle and navigation context. Keep the existing default view unchanged unless selected by the user.
- Reuse the established image/GIF/video playback and Fit/Fill behavior. Play only the active/visible playable media, honor existing mute/loop/playback settings, and pause/release off-screen or background resources. Use bounded prefetch and decoder concurrency; no unbounded downloads or duplicate caches.
- An optional timed auto-advance is off by default, user-configurable, paused when interacting where appropriate, and stops safely at the end or when leaving the feed. Keep accessible playback and Back controls; restore gallery position on return.
- **Acceptance:** verify filtered and shuffled order, scroll/snap, portrait/landscape, images/GIF/video, pause and resource bounds, offline unavailable media, end of feed, Back and gallery state retention. Review screenshots and performance on both emulator profiles. Only start this milestone when the prior milestones are verified.

### Beta release and autonomy gates

- Work sequentially from v0.8.11 and each preceding verified candidate; use dedicated development branches and a reviewed Beta release integration branch/tag rather than shipping an unfinished development branch. Preserve the Stable baseline and channel. Use the existing compatible signing identity, unique ascending numeric versions/version codes and the documented [release process](RELEASES.md). No tag/assets are overwritten, no stable promotion or downgrade is assumed.
- For each milestone, record the six required feature scenario perspectives and version plan before implementation; run the complete [Test Lab](TEST_LAB.md) on the exact candidate (both emulators, browser, visual/performance, version-specific coverage and independent evidence audit). Review screenshots, raw evidence and genuine warnings. Fix failures and rerun. Verification uses synthetic fixtures; physical device and real Eagle checks stay explicitly open.
- Publish completed, signed and fully verified milestones as GitHub prereleases only. Verify the signed Beta channel, checksums, all five assets, original signer, availability and updater selection as specified in [Updates](UPDATES.md). Do not publish a blocked or incompletely qualified milestone; do not advance a dependent release on an unsafe foundation. Prepare the latest usable Beta and a residual physical acceptance checklist. No Stable publication without separate approval.
- Adapt routine implementation and reversible UI details within the documented scope. Defer decisions that require unsupported interfaces, destructive changes, major new product design, new paid infrastructure or user data. Continue independent approved investigation where safe; report blocked items accurately.

## Web Capture & Browser Integration — after the initial v0.9.x Beta sequence (proposed)

- Evaluate a Firefox for Android extension as the preferred first approach, reusing the import queue rather than adding a second importer.
- Investigate individual and batch media capture, source URL retention, preview, and a secure handoff to WingShelf or the paired Connect service.
- Compare Android WebExtension API coverage, distribution and permission requirements against an integrated browser or desktop-plugin approach. The browser integration mechanism and site/format coverage remain to be verified.
- Design a reusable capture core with single-item selection, batch gallery, format/resolution filters, screenshots, source metadata, and a Scroll & Collect session that discovers newly loaded media during manual scrolling. Evaluate optional bounded auto-scroll and per-site adapters only where supported; no universal site coverage is promised.
- Keep Android share-menu import available for browsers without compatible extensions. Evaluate shared desktop/mobile WebExtension code only where useful; use original UI and verify licenses before reusing third-party code or assets.

## Advanced organization and discovery — later milestones (proposed)

- Audit relevant Eagle Desktop features against current WingShelf coverage and supported APIs before agreeing release scope. Explore Smart Folders and saved-search interoperability, manual multi-name creation, additional tag management, configurable Quick Actions and bulk rename.
- Explore deterministic metadata rules (filename parsing, folder-based tags and optional sidecar metadata) with previews, provenance, field-level selection and conflict handling. Consider explicit folder-based auto-tagging and similar-tag suggestions only with appropriate confirmation.
- Explore related media based on existing tags and metadata first; semantic similarity belongs to the later AI phase. Investigate optional reverse image search, duplicate detection, OCR, color search and native sharing/export with explicit destinations.
- Independently managed local WingShelf libraries and other sources are exploratory; no cloud account is required.

## Media tools and mobile plugin ecosystem — later milestones (exploratory)

- Explore non-destructive video markers, storyboard/contact-sheet previews, single or sampled multi-frame extraction, clip trimming and GIF creation from a selected video interval. Provide timeline preview, adjustable output resolution/frame rate/loop, file-size estimate and explicit save/export/import destination; preserve source media. Evaluate optional animated WebP and MP4 alternatives, using bounded Android or authorized desktop processing depending on feasibility.
- Evaluate configurable URL and search-based metadata providers after local extraction and import foundations. Prefer supported sources, explicit permissions, source attribution, per-field previews, batch controls and conflict handling. A declarative provider registry may precede an executable extension system.
- Evaluate compatibility with Eagle's desktop plugin API and develop original mobile equivalents or supported integrations where direct compatibility is not feasible, respecting licenses.
- Explore a mobile extension architecture with explicit permissions and documented interfaces. Do not promise universal desktop-plugin compatibility.

## Smart Discovery and AI integration — v1.0 and beyond (exploratory)

- Explore semantic media search and indexing, preferably processed on the desktop, including reuse of existing indexes where supported.
- Integrate local AI models through Ollama; evaluate optional compatible providers and existing local assistant services.
- Optional AI-assisted tag suggestions, title/description enrichment, metadata providers, organization and related-media discovery, with field-level provenance and user approval before metadata changes. Preserve source metadata and prefer local processing.
- Provide an in-app conversational interface with authorized library search tools and optional relevant media in AI-generated responses.
- Maintain explicit data-access permissions and local-first processing.

## Development principles

- Preserve compatibility with existing paired devices and offline libraries where possible.
- Keep library writes explicitly authorized and use documented Eagle interfaces.
- Prioritize security, data integrity and reliable synchronization.
- Verify automated tests and available staging checks before shipping; record real desktop/Android acceptance separately under [the release process](RELEASES.md).

## Feedback

Feature proposals and bug reports are welcome through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).
