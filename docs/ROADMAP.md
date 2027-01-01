# Roadmap

WingShelf aims to extend Eagle's desktop library workflows to Android while preserving local-first storage, explicit device authorization and user control.

Version ranges indicate planning targets. Release dates and final scope remain open. For completed work, see [project status](PROJECT_STATUS.md) and the [changelog](../CHANGELOG.md). For pending verification, see [known issues](KNOWN_ISSUES.md). Track approved, actionable work through [GitHub Issues](https://github.com/Tintos-ui/WingShelf/issues).

## Current priorities

Follow the [maintainer policy](DECISIONS.md#maintainer-policy). The historical version sections below preserve design context. Check the active Beta and open issues before selecting work. Group related changes for testing and report completed milestones, material risks and blockers.

1. **Reliability.** Prioritize data loss, pairing, offline recovery and playback regressions. Retest [real Eagle imports](https://github.com/Tintos-ui/WingShelf/issues/15) independently. Review security boundaries and compare catalog latency, peak memory and media responsiveness against the recorded baseline.
2. **Compare and organize.** The [Media Wall comparison](IMAGE_TOOLS.md#compare-two-images-in-media-wall) and exact aspect presets are in the [build 910 candidate](../test-lab/versions/0.10.8.json). Verify how real catalog rotation and missing dimensions affect results. Follow up with [pixel ceilings](superpowers/plans/2026-12-31-dimension-bounds.md) in the same Properties panel.
3. **Mobile workflows.** Revisit capture handoff, precise GIF selection, storyboard exports, annotations and playlist recovery using device feedback. Consolidate duplicate actions and preserve accessible alternatives. Measure resize quality, time and memory before offering larger exports.
4. **Optional local AI, last.** Keep model discovery, reviewed suggestions and chat isolated behind the existing paired library boundary. Use synthetic fixtures for authorization, cancellation and offline tests. Require a separate review before changing privacy or network boundaries.

### Desktop workflow comparison

Use the [Eagle comparison guide](https://en.eagle.cool/support/article/how-to-compare-photos-and-view-detailed-information-in-eagle) and [search examples](https://en.eagle.cool/blog/post/how-to-search-for-files-in-eagle) for task definitions. Review plugin demand, licensing and required permissions before choosing another implementation. Use original code and artwork. No marketplace ranking or binary compatibility is assumed.

| Priority | Task | Existing mobile route | Next evidence |
| --- | --- | --- | --- |
| 1 | Narrow a large catalog | Filters → Properties, exact proportions in build 910 | Compare live and offline IDs, including select all, missing dimensions, mixed versions and protected folders. Measure the same query on a phone. |
| 2 | Compare two photos | Media Wall → Compare → Tones | Check transparent PNGs, rotation, full screen, memory and original hashes. The preview samples brightness only. |
| 3 | Inspect metadata before organizing | [Metadata Inspector](METADATA_INSPECTOR.md) and [Library Insights](LIBRARY_INSIGHTS.md) | Try synthetic EXIF rotation and incomplete fields. Reuse the missing source and description lists. Max rating zero already finds unrated items. |
| 4 | Collect browser media | [Web Capture](WEB_CAPTURE.md) and explicit Android share | Check one signed Firefox Android handoff, receipt and retry with public fixtures before expanding site coverage. |

Keep measurements from host benchmarks separate from physical results. Validate each change against an existing user action before adding a new command or background process.

## Feedback after v0.10.4

[v0.10.5 Beta](PROJECT_STATUS.md#v0105-beta) includes direct library switching, revised Back navigation, feed controls, detail video zoom, combined playback settings and [GIF export up to 12 seconds](VIDEO_TOOLS.md). Compare these changes with the [original phone observations](KNOWN_ISSUES.md#interaction-follow-up) in one [device session](KNOWN_ISSUES.md#v0105-checks). Check export time, haptics and discoverability before further redesign.

- **Longer-term research.** Assess user-initiated video imports from services such as Instagram and Reddit through supported browser sharing or extension APIs. Distinguish permitted media access from a shared page URL. Check rights, site rules and technical feasibility separately.

## v0.10.4 planning

The [single library model](DECISIONS.md#one-local-library-model), video and GIF player replacements and the [Android reference device](DECISIONS.md#android-reference-device) share this milestone. Published as [v0.10.4 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.4) on 2026-12-30. [Physical acceptance](KNOWN_ISSUES.md#v0104-device-acceptance) remains open.

- Upgrade existing libraries once, offline and restartably. Preserve downloaded originals, folder paths, item dates, tags, ratings, notes, saved views, Trash, pairing identities, conflicts and pending edits or transfers. Verify the migrated catalog before switching. Reuse local bytes where safe. Never discard an existing original because the new picker or player rejects its format.
- Create libraries on the device. Offer **Import from Eagle** for the authorized library, selected folders or selected items. Show what is already present and what needs downloading. Keep a manual sync link optional. Adding media locally never authorizes a desktop upload.
- Use one **Add media** action in every library. Include the Android picker, files, sharing, reviewed web links, explicit paste and compatible keyboard media. Preserve an animated original when supplied. Distinguish files from link-only or still-image input before saving.
- Separate original storage, previews, playback and editing. Keep files that lack a renderer available for organization and export. Use the same format rules for local and Eagle media. Do not execute imported content or change originals to make a preview work.

### Playback proposals

**Video.** Prioritize [opening a video and pressing Play](KNOWN_ISSUES.md#video-playback-investigation). Use a common Android playback path for the detail viewer and [Media Feed](MEDIA_FEED.md). The Android engine is [Media3 ExoPlayer](https://developer.android.com/media/media3/exoplayer/supported-formats) with hardware decoding where available. Use a single WebView fallback attempt for a decoder failure or unsupported track. Retain seeking, audio focus, Fit/Fill, immersive controls, rotation, resume and [video tools](VIDEO_TOOLS.md). Stop hidden playback immediately.

**Format coverage.** Start with MP4, M4V, MOV, WebM and MKV. Include existing OGV originals and evaluate AVI, FLV, 3GP and 3G2. Check H.264, HEVC, VP9 and AV1 with representative audio tracks. Record results for each actual combination, including seeking and audio. These are test targets, not verified support claims.

**Integrity and recovery.** Distinguish unreachable media, incomplete transfers, unsupported tracks and playback failures. Report uncertainty when the cause is unknown. Offer a retry or a targeted new download from the authorized source. Verify the replacement before switching and preserve the original on failure.

**Animated images.** Rebuild GIF playback around the original frame durations and elapsed time. Separate pausing on the current frame from showing a poster. Retain frame stepping, accurate resume, loops, transparency and immersive controls. Reuse buffers, bound active gallery previews and stop off-screen decoding. Include animated WebP as a compatibility target.

Use the [reference device test plan](TEST_LAB.md#android-reference-profile) for this milestone. Dedicated audio, document and HTML viewers remain future work.

## v0.10.0 through v0.10.3 · [combined public Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.10.3)

[Local libraries](LOCAL_LIBRARIES.md), immersive browsing and organization, [two-way folder links](LIBRARY_LINKS.md), [Web capture](WEB_CAPTURE.md) and [video tools](VIDEO_TOOLS.md) shipped as one Beta update. Validate on hardware before expanding scope. AI integration remains future work.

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
| v0.9.1 | Mobile Media Import | Synthetic transfer tested. Real Eagle check after v0.9.4 Beta. |
| v0.9.2 | Metadata Inspector | Read-only extraction and explicit mapping verified |
| v0.9.3 | Library Insights & Organization | Scoped, accurate analysis and previews verified |
| v0.9.4 | Media Feed (optional) | Shipped as the cumulative public Beta. Playback and navigation tested on emulators. |

[v0.9.0 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.9.0) shipped with [Multi-Library Support](MULTI_LIBRARY.md). [v0.9.4 Beta](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.9.4) was published on 2026-12-29. It includes the work from v0.9.1 through v0.9.3. Those milestones have no separate releases. The real Eagle import check in [#15](https://github.com/Tintos-ui/WingShelf/issues/15) remains open and is required before a Stable release of these features.

### v0.9.0 — Multi-Library Support

- Add a library selector at the top of the existing navigation and a compact Manage Libraries destination. Show a recognizable library name, the selected library, Live/Offline/Unavailable state and the last successful sync when known. Reuse the existing pairing flow for adding a library. Allow a local display-name override; never rename the actual Eagle library as a side effect.
- Support independent authorized pairings for previously paired Eagle libraries, including separate desktop endpoints where available. Bind each to a verified library identity rather than a display name or IP address. Connect serves only the active authorized Eagle library. If it is inactive, allow its available offline data; do not silently switch Eagle, expose another library or treat an unavailable catalog as empty.
- Scope catalog, files, downloads, Trash, tombstones, restored-local overlay, exclusions, folder/tag organization, pinned searches, history, sync rules, permissions and durable pending edits to the correct library. Retain appropriate app-wide display/playback/update preferences. Avoid global item-ID assumptions, including where two libraries have identical IDs.
- Migrate the current single pairing and its existing data in place, without forced re-pairing, implicit deletion or clearing the old data before validation. Migration must be restart-safe and must not silently reset settings, journals or offline media.
- On a library switch, complete or safely suspend in-flight operations, clear stale UI state and reject late results from the old scope. Retain pending work for its original library. Resume writes only with the matching active, authorized library. Confirm any connection removal, preserving retained data unless the user separately confirms its deletion.
- **Acceptance:** upgrade a populated v0.8.11 fixture; add two libraries with overlapping item IDs, switch connected/offline and restart; confirm correct names, media, favorites, Trash, restored items, exclusions and pending journal. Test revoked/protected scope, inactive remote library, interrupted migration, switch during sync and stale responses. No cross-library read or mutation. Verify on both emulator profiles; real Eagle switching remains a targeted physical check.

The original gates below still apply to Stable. For the cumulative v0.9.4 and v0.10.3 Betas, synthetic transfer tests and disclosure of outstanding real-host acceptance precede publication.

### v0.9.1 — Mobile Media Import

- Default to manual synchronization with an accessible toolbar button, status and long-press options. Allow per-library open, reconnect and continuous experimental triggers. Include only explicitly approved imports in manual sync. The desktop import permission is separate from editing.

- Add an Import entry and support Android Share and the system document/media picker for supported images, GIFs and videos, including multiple selections where supported. Obtain media through authorized content URIs; stage private durable copies without altering or deleting the originals. Do not fetch arbitrary shared web pages or introduce a browser extension in this release.
- Present a review queue with thumbnails or format-appropriate fallback, filename, size, source URL when provided, target library and existing authorized folder, optional editable supported metadata and clear progress/state. Require explicit destination selection and confirmation before transferring. Offline imports remain queued for that exact destination.
- Detect exact duplicates within staged/known local data; check the target library when a supported reliable lookup is available. Label the limits of duplicate detection rather than claiming universal deduplication. Never silently discard, overwrite or silently redirect an import.
- Use only verified, documented Eagle import operations through an authenticated, library-scoped native bridge. Check destination identity, folder protection, permissions and supported format before transfer. Use bounded streaming, safe filenames, file/storage checks, cancellation, progress, durable retry and a verified result. An ambiguous acknowledgement requires reconciliation before retry; do not create duplicate items blindly.
- **Acceptance:** share/pick supported files, queue offline, restart, change libraries, restore connectivity, confirm/deny an import, cancel and retry a failed or uncertain transfer. Reject revoked/protected or wrong-library destinations, malformed input, unsupported formats and insufficient storage. Verify exact duplicate behavior and original preservation. Test Connect and Android end to end using disposable fixtures. The real Eagle API must be supported; if a safe end-to-end import cannot be demonstrated, do not mark this milestone complete or publish it as such.

### v0.9.2 — Metadata Inspector

[Usage guide](METADATA_INSPECTOR.md) · included in the cumulative v0.9.4 Beta.

- Extend the existing media Info view with a read-only Metadata section and reuse it in the import review. Show available embedded EXIF, IPTC, XMP and platform-supported video/container properties: technical dimensions, duration/format, dates, title, description, creator, keywords and source reference where present. Display field provenance and distinguish Eagle catalog metadata, file metadata and user-entered values.
- Process supported local/queued files on-device or use existing authenticated scoped media access. Avoid unrequested original downloads or external services. Make absent, unsupported, malformed or unavailable values explicit. Bound parser work and memory. Preserve original bytes and metadata.
- Allow field-by-field preview and optional mapping to supported Eagle metadata fields only through the existing authorized editing/confirmation workflow. Preserve existing nonempty values by default; no automatic overwrite, assignment or external enrichment. Do not treat unsupported creator/date fields as writable. Location data stays local; exclude location from automatic mapping and hide sensitive values by default.
- **Acceptance:** fixtures containing representative EXIF/IPTC/XMP, GIF and video, including missing/malformed metadata; compare expected values/provenance, assert original preservation and no unauthorized mutation. Test selection, cancellation, existing-value conflict and pending edit retention. Unsupported formats must fail gracefully.

### v0.9.3 — Library Insights & Organization

[Usage guide](LIBRARY_INSIGHTS.md) · included in the cumulative v0.9.4 Beta.

- Add a read-only Library Insights destination using the established dark navigation and card/list style. Show the selected library and whether statistics represent the entire authorized live catalog or the downloaded offline subset; unknown values are not zero.
- Provide totals by supported media type/format, accurate local storage using the existing Storage Overview accounting, tag/folder summaries, untagged and uncategorized counts, and per-library import history. Reuse existing filters and gallery destinations where possible so a statistic can lead to its matching media. Avoid duplicate storage UI and do not infer inaccessible/protected data.
- Offer deterministic, preview-only organization suggestions (e.g. missing tags, folder association or source/description), showing the basis and affected visible items. No background bulk changes, automatic tag assignment, auto-merge, external lookup, AI or undocumented Smart Folder writes in this phase.
- **Acceptance:** compare counts against known live and offline fixtures, including an empty library, nested folders, restricted data and overlapping IDs. Verify import history and scope after library switches/restart, correct filtering, absence of writes, and bounded performance on the large-library fixture.

### v0.9.4 — Media Feed (optional)

[Usage guide](MEDIA_FEED.md) · included in the cumulative v0.9.4 Beta.

- Add an explicit alternative view mode, not a replacement for the existing gallery, focus viewer or Media Wall. Use a vertical feed with continuous scroll and optional full-screen snapping, retaining the current library, folder, filters, sort/shuffle and navigation context. Keep the existing default view unchanged unless selected by the user.
- Reuse the established image/GIF/video playback and Fit/Fill behavior. Play only the active/visible playable media, honor existing mute/loop/playback settings, and pause/release off-screen or background resources. Use bounded prefetch and decoder concurrency; no unbounded downloads or duplicate caches.
- An optional timed auto-advance is off by default, user-configurable, paused when interacting where appropriate, and stops safely at the end or when leaving the feed. Keep accessible playback and Back controls; restore gallery position on return.
- **Acceptance:** verify filtered and shuffled order, scroll/snap, portrait/landscape, images/GIF/video, pause and resource bounds, offline unavailable media, end of feed, Back and gallery state retention. Review screenshots and performance on both emulator profiles. Only start this milestone when the prior milestones are verified.

### Beta release and autonomy gates

- Work sequentially from v0.8.11 and each preceding verified candidate; use dedicated development branches and a reviewed Beta release integration branch/tag rather than shipping an unfinished development branch. Preserve the Stable baseline and channel. Use the existing compatible signing identity, unique ascending numeric versions/version codes and the documented [release process](RELEASES.md). No tag/assets are overwritten, no stable promotion or downgrade is assumed.
- For each milestone, record the six required feature scenario perspectives and version plan before implementation; run the complete [Test Lab](TEST_LAB.md) on the exact candidate (current Android reference profile, browser, visual/performance, version-specific coverage and independent evidence audit). Review screenshots, raw evidence and genuine warnings. Fix failures and rerun. Verification uses synthetic fixtures; physical device and real Eagle checks stay explicitly open.
- For v0.9.4 and v0.10.3, the real-host import check follows the public Beta. Require a reviewed integration commit, a complete Test Lab pass, signed Beta assets, checksum and availability checks, correct prerelease status and both updater checks. No Stable promotion without separate approval.
- Adapt routine implementation and reversible UI details within the documented scope. Defer decisions that require unsupported interfaces, destructive changes, major new product design, new paid infrastructure or user data. Continue independent approved investigation where safe; report blocked items accurately.

## Web Capture & Browser Integration

The [Mobile Browser Extension](WEB_CAPTURE.md) supports explicit media selection. Firefox for Android is the current compatibility target. Verify handoff, file retrieval and import separately for each supported browser.

- Design a reusable capture core with single-item selection, batch gallery, format/resolution filters, screenshots, source metadata, and a Scroll & Collect session that discovers newly loaded media during manual scrolling. Evaluate optional bounded auto-scroll and per-site adapters only where supported; no universal site coverage is promised.
- Keep Android share-menu import available for browsers without compatible extensions. Evaluate shared desktop/mobile WebExtension code only where useful; use original UI and verify licenses before reusing third-party code or assets.

## Advanced organization and discovery — later milestones (proposed)

- Audit relevant Eagle Desktop features against current WingShelf coverage and supported APIs before agreeing release scope. Explore Smart Folders and saved-search interoperability, manual multi-name creation, additional tag management, configurable Quick Actions and bulk rename.
- Explore deterministic metadata rules (filename parsing, folder-based tags and optional sidecar metadata) with previews, provenance, field-level selection and conflict handling. Consider explicit folder-based auto-tagging and similar-tag suggestions only with appropriate confirmation.
- Explore related media based on existing tags and metadata first; semantic similarity belongs to the later AI phase. Investigate optional reverse image search, duplicate detection, OCR, color search and native sharing/export with explicit destinations.
- Additional sources remain exploratory. On-device libraries are available in the Beta without a cloud account.

## Media tools and mobile plugin ecosystem — later milestones (exploratory)

- After [frame extraction and GIF creation](VIDEO_TOOLS.md), explore non-destructive video markers, storyboard previews, multi-frame extraction and clip trimming. Provide timeline preview, adjustable output resolution/frame rate/loop, file-size estimate and explicit save/export/import destination; preserve source media. Evaluate optional animated WebP and MP4 alternatives, using bounded Android or authorized desktop processing depending on feasibility.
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
