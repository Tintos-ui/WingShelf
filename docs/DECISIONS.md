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

## One local library model

The plan for v0.10.4 uses the same local library and controls regardless of media origin. Migrate legacy paired downloads once during upgrade, without a permanent conversion command. Retain Eagle as an optional import source and manual sync destination. Keep the existing pairing and its outstanding operations bound to the correct library. PC-only items require an explicit download. See [the plan](ROADMAP.md#v0104-planning).

## Android reference device

Use the Samsung Galaxy A56 5G on its current Android release as the primary development and acceptance target, starting with the [video and GIF player overhaul](ROADMAP.md#playback-proposals) in v0.10.4. Focus routine device testing on that OS generation. Preserve upgrades from earlier WingShelf releases on the current OS. This changes test priorities and leaves installation requirements unchanged. Select decoders by the capabilities available at runtime. Keep [emulator results and hardware evidence](TEST_LAB.md#android-reference-profile) separate.

## 2026-12-30 · independent libraries

Version 0.10.3 uses managed copies for predictable offline access and portable backups. Existing paired downloads remain separate. Bidirectional sync uses explicit, folder-scoped reviews and a common metadata baseline. Desktop folder IDs never become local assignments. Upload uncertainty requires checking an existing receipt before retrying.

## Tag organization for v0.8.6 planning (2026-12-21)

Keep tag groups for browsing related terms and merges for consolidating names. A separate synonym system is outside this scope.

**Split merged tag** will replace the destination on every item that currently carries it with the tags selected for the merge. Keep unrelated tags. The destination survives only if it was itself selected, even when it already existed in Eagle. For example, splitting `Vehicle` yields `Car` and `Automobile` if those were the two selections. Selecting all three retains `Vehicle` as well.

This single rule needs only a mapping of tag names. It applies to items tagged before or after the merge, so items can gain tags they never had or lose a pre-existing destination. Preview the resulting tag set and affected item count before confirmation. See [issue #2](https://github.com/Tintos-ui/WingShelf/issues/2) for the implementation checklist.

**Case-insensitive tag names.** Search and include/exclude filters treat case variants as the same name. New assignments reuse known spelling and prevent new case-only duplicates; the exact spelling of existing tags and assignments remains unchanged. If a library already contains variants, keep them as separate native identities for explicit cleanup using Rename or Merge. Never automatically merge them. Explicit bulk removal matches the case-insensitive name. When multiple existing spellings make a write ambiguous, require an exact choice rather than guessing. See [the metadata guide](METADATA-SYNC.md) for protection and older-Eagle limits.

## Future decision records

Add a short dated entry only when a consequential choice has been approved. State the decision, alternatives considered, rationale, trade-offs and relevant issue or commit. Amend or supersede outdated decisions; do not record every routine code change.


### v0.8.6 organization decisions (development branch)

- Tag groups organize tags without changing media assignments. Merges instead use native Eagle mutations. No synonym system or per-item merge history is planned.
- A desktop-local, library-scoped record stores only confirmed constituent names and the destination. Selected destinations count as a constituent; unselected destinations are removed during a split. Repeated merges into the same destination accumulate confirmed constituents. Renaming a merged destination moves its record; nested records remain dormant until their tag is available again. Legacy same-case variants are not recreated arbitrarily, and old unrecorded merges are not inferred.
- Split previews use current affected items rather than historical item IDs. Each edit preserves unrelated tags, uses optimistic conflict checks and verified native saves; a stale preview or protection change stops the process. Processing is sequential and partial progress is possible.
- Root and child folder creation plus name/description editing use supported Eagle folder APIs. No media deletion, folder deletion or moving folder nodes in this scope.
- Paste defaults to add; replace is a separate explicit action. Both use the existing item edit journal, including pending conflict safeguards.

## v0.8.7 — library management decisions (2026-12-21)

- Dedicated Tag Manager and Folder Manager; the fixed Five-Star destination is redundant with rating filters and saved searches. Home resets the active gallery filters only.
- Use the live folder list to reconcile empty and nested folders, retain protection checks from library info, and never retry a creation automatically when verification is inconclusive.
- Distinguish Remove Download (local storage, persistent item exclusion) from Move to Trash (library mutation). Eagle owns Trash. Only supported native operations are used; no auto-purge, direct disk mutation, or fabricated restore/delete API.
- Replace attempted automatic shutdown/restart with a guided manual exit and restart because real device acceptance showed the automatic path was unreliable. Retain signature, backup and startup verification.
- Multi-library pairing and independent storage are a separate v0.9.0 milestone, not part of this release.


## v0.8.8 — refinement decisions (2026-12-21)

- Prefer direct organization tabs, explicit checkbox selection, compact list rows and bounded scrolling action controls. Keep merge history in overflow.
- Remove tag favorites from current UI, not historical stored data or saved-search favorites. Use visual group color choices.
- The active catalog omitted Trash items in real use. Add a scoped read-only compatibility reader for the Eagle item metadata layout, with bounded preview and explicit incomplete-result handling. Keep Eagle authoritative for all writes. No unsupported restore, permanent-delete or auto-purge.
- The documented Tag API does not expose a deletion method; offer previewed removal of exact tag assignments from matching active media instead, preserving native tag definitions and groups. No direct file writes.

## v0.8.9 — mobile refinement
- Keep the established long-press selection and normal viewer. A compact bottom action bar exposes secondary operations on demand, while the tag manager retains its existing safe workflows. Do not equate an accepted feature with a frozen design.
- Keep folder appearance and Quick Access preferences separate from Eagle metadata until specific supported color/icon interoperability is verified. Android stores them by paired library in its existing private organization store; no additional desktop writes, library migrations or elevated permissions.
- Recent search history records completed interactions (Enter, leaving the search field or deliberately reopening a recent query), not debounce requests. Preserve saved search profiles independently; expose history clearing and opt-out.
- Unassigned-folder and file-property filters use the same normalized model in online and offline gallery queries, saved searches and temporary galleries.

## Maintainer policy

On 2026-12-30 the maintainer delegated ongoing operational responsibility to the development lead. Standing approval replaces per-task approval for routine work while preserving maintainer control over consequential decisions.

- Within the approved [roadmap](ROADMAP.md), the lead may implement routine changes, fix bugs, make small reversible UI, UX and technical improvements, run and maintain tests, and maintain the repository.
- Obtain separate explicit maintainer approval for major product, architecture or design decisions, destructive changes, new paid services, signing key changes and fundamental security changes. Discuss significant designs with alternatives and mockups where useful. A proposal or design agreement alone does not authorize implementation outside the approved scope.
- The lead may publish an in-scope Beta only after all [release checks](RELEASES.md) pass. Stable publication always requires separate explicit maintainer approval. Hands-on acceptance remains separate.

## WingShelf Test Lab (2026-12-21)

- Use standard GitHub-hosted Linux runners in this repository and synthetic fixtures. Avoid new paid infrastructure, external model credentials and maintainer hardware for routine checks.
- Combine Playwright with Espresso-Web and UI Automator. Re-render a fixed source revision for visual comparisons on the same runner. Keep noisy host performance warnings advisory.
- Before a version handover, cross-check the full checklist against raw artifacts, then review the actual changes and images. Keep AI correction loops inside approved development assignments. Production signing, publication approval and hands-on acceptance remain separate. See [Test Lab](TEST_LAB.md).

## Independent Android Trash (v0.8.10)

Eagle does not currently expose a verified, reliable complete Trash lifecycle for this integration. WingShelf secures a local copy before any supported, authorized desktop Move to Trash request. Local restoration and final deletion are independent; no delayed destructive desktop request or direct Eagle library write is performed. Keep per-pairing tombstones across sync and restarts, preserve locally restored originals when Eagle no longer lists them, and offer explicit re-inclusion of permanently excluded items. Separate local media from ordinary sync snapshots; never purge automatically.

## Multi-Library Support · v0.9.0 Beta

Retain the per-pairing data layout and the original Keystore identity. A native, authenticated device ID owns each local workspace. The desktop library scope is pinned after verification. Names and addresses are display information. Switching never opens another Eagle library remotely. Disconnecting is explicit and retains stored media and pending work without transferring them to another pairing.

## Manual sync and approved imports · v0.9.1 development

Manual sync gives a transfer a predictable start. New pairings have no automatic schedule. Preserve explicitly saved preferences, label continuous mode experimental and keep automatic schedules independent of import consent. One manual run can process confirmed files in series together with ordinary sync work. An edited draft requires fresh approval. During transfer, hold Android library switching and check the active desktop library around each native call. A change or an uncertain result stops the batch without automatic replay. The real-host check in [#15](https://github.com/Tintos-ui/WingShelf/issues/15) must record what happened to both disposable libraries.

## Browsing and organization · v0.9.2–0.9.4 development

Reading embedded fields and previewing an organization suggestion never grants write access. Keep the existing editing and import confirmation paths. Reuse scoped gallery identifiers, authorized media routes and playback preferences for Media Feed. Its shuffle and timed navigation belong to the viewing session, so leaving it can restore the original gallery.

## Cumulative Beta · 2026-12-29

Only v0.9.4 is approved for the next public Beta. It includes the work from v0.9.1 through v0.9.3. Those milestones have no separate releases. The real Eagle import check in [#15](https://github.com/Tintos-ui/WingShelf/issues/15) moves to post-Beta testing and remains required before a Stable release of these features. No automatic transfer of drafts or unconfirmed imports is permitted. Keep the original signing identities, per-library permissions and the Stable release unchanged.
