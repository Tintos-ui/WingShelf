# Engineering decisions

Records established choices and their rationale. Proposed features and unapproved architecture changes belong in [roadmap](ROADMAP.md).

| Decision | Rationale and implications |
| --- | --- |
| Android first, Eagle companion | Mobile UX is the primary product surface. Eagle remains the current source for live library data; new independent features should not break that integration. |
| Shared viewer with native Android host | The canonical web UI is maintained once and copied into the APK for offline use. Native Android owns connection, offline storage, queued edits and update installation. Synchronize and verify assets after frontend edits. |
| Paired-only, local-first production access (v0.8.2+) | Production standalone browser access, password login and anonymous developer access were retired. Use revocable device credentials on trusted private LANs. GitHub distributes software, not user libraries. |
| Authorized native metadata writes (v0.8.0+) | Keep the external Eagle HTTP adapter read-only. Native plugin writes are explicitly enabled per library, narrowly scoped and conflict-aware; no direct library-file mutation. |
| Local organization and search (v0.8.4–0.8.5) | Saved searches and favorites are scoped to a device/library. Tag Folders represent native Eagle tag groups, distinct from media folders; merging requires an impact preview and confirmation. |
| Compatible signed updates | Preserve application/plugin identity, original Android signer and data locations. Stable/Beta are separate eligibility channels; publish signed, verified artifacts only. |
| Current source and versioned knowledge (2026-12-21) | The repository is the implementation and public documentation source of truth. Use a single status page, focused guides, a roadmap for proposals, issues for actionable work and a compact handover. Private discussion and data stay outside the public repository. Docs-only updates do not bump software versions. |

## Tag organization for v0.8.6 planning (2026-12-21)

Keep tag groups for browsing related terms and merges for consolidating names. A separate synonym system is outside this scope.

**Split merged tag** will assign all constituent names to every item currently carrying the destination, including later additions. A mapping of tag names avoids keeping a snapshot of each item's prior assignments. The trade-off is that items can gain tags they never had. The preview must show that effect before confirmation. Destination retention remains open. See [issue #2](https://github.com/Tintos-ui/WingShelf/issues/2) for the implementation checklist.

## Future decision records

Add a short dated entry only when a consequential choice has been approved. State the decision, alternatives considered, rationale, trade-offs and relevant issue or commit. Amend or supersede outdated decisions; do not record every routine code change.
