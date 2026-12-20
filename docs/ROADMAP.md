# Roadmap

The first public release is v0.7.6. Its direct Android update was accepted; the desktop update exposed an Eagle runtime compatibility issue. New versions require explicit scope and release approval.

## v0.7.7 — Desktop update hotfix (acceptance candidate)

- Correct the HTTPS transport and report update status, errors, last check attempt and repository link.
- Confirm the one-time updater repair on the affected Windows installation, then test the next approved GitHub release end to end.
- Android features remain unchanged.

## v0.7.6 — Secure defaults (first public release)

- Paired-only service access; standalone browser viewer and anonymous test mode retired in v0.8.2.
- Existing user settings and paired devices retained.
- Public documentation, release assets, Issues, Discussions and confidential vulnerability reporting enabled.

## v0.7.4 — UX polish and update manager

- Reworked Android focus mode: keep the WebView in place and control system bars separately, avoid black frames, preserve transitions, playback, zoom, Fit/Fill, double tap, swipe, rotation and Android Back.
- Move sorting out of general settings into the filter menu; separate Shuffle from sort order.
- Integrate the previously approved Variant A icon for the v0.7.4 build.
- Local update manager and private GitHub releases: version comparison, release notes, package import, safe desktop installation with backup/recovery, paired LAN Android updates with signature verification and system confirmation.
- No Eagle write access or library uploads to GitHub.
- The private v0.7.4 build passed the user's acceptance checklist; full cross-version update distribution still needs a newer signed release.

## v0.7.5 — WingShelf and independent updates (private acceptance completed)

- Selected Variant 2 Minimal Eagle logo, consistent WingShelf / WingShelf Connect names, English UI, messages and documentation.
- MIT licensing and community feedback templates prepared; public repository and GitHub releases require separate approval.
- Implemented direct signed Android updates from GitHub without requiring the PC, Stable/Beta selection, automatic checks with manual installation, and configurable media-wall control visibility.

## Search and tags (proposed)

- Multiple tags, AND/OR filters, consistent live/offline behavior, advanced search.
- Tag groups/categories: initially manual, later optional local AI suggestions. No automatic changes to original tags without approval.

## Later milestones

- Android share menu, import queue and a dedicated Firefox Android WebExtension; prefer documented interfaces.
- Explicit, documented Eagle write operations with preview, deduplication, device authentication and a conflict strategy; plan bidirectional sync separately.
- Mobile plugin architecture: evaluate compatibility with Eagle's desktop plugin API and develop mobile equivalents where direct execution is impossible. No promise of unmodified plugin execution on Android.
- Integration with the local Eagle AI (Ollama): separate chat UI, library search tools and optional relevant media in replies. AI search/indexing preferably runs on a capable desktop; mobile displays results. Keep this integration distinct from other personal assistant projects, with explicit data and permission boundaries.
