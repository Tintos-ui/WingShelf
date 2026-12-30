# Product and engineering requirements

Durable requirements. For released coverage, see [project status](PROJECT_STATUS.md); for proposed future features, see [roadmap](ROADMAP.md).

## Standalone access and transfer boundaries

Users can create and populate an on-device library offline. Original bytes must survive loss of access to the provider. Restore to a new identity. A linked folder comparison requires explicit selection and confirmation before transmission. Never infer a deletion from a missing peer item. Web links require review before a network request. Derived media must leave originals intact.

## Product and experience

- WingShelf is a standalone Android application and an unofficial Eagle Desktop companion. Preserve a reliable Eagle integration while expanding independent mobile workflows.
- Prioritize a coherent, responsive Android experience: clear navigation and search, thumb-friendly controls, adjustable density, accessible actions and predictable Back behavior.
- Support portrait and landscape, layout changes, system bars and keyboard transitions. Preserve navigation, selection and editing context.
- Support still images, animated GIFs and video with immersive viewing, Fit/Fill, pinch and swipe. Keep gestures compatible with organizing and bounded resource usage.
- Make online/offline state, downloads, pending edits, conflicts and partial failures understandable. Allow intentional offline use and manual synchronization.
- Keep media folders, Tag Folders and saved search profiles conceptually distinct. Make global changes previewable, deliberate and confirmed.

## Local collection and media requirements

- Use the same on-device controls for new and migrated collections. Preserve the previous pairing as an optional connection with its own pending operations. Local additions never imply upload permission.
- Distinguish storing the original, previewing it, playing its tracks and creating derivatives. Preserve the original throughout. Review clipboard imports explicitly and retain animation when present in the supplied bytes.
- Prioritize direct video playback, accurate GIF timing and memory bounds on the [Android reference device](DECISIONS.md#android-reference-device). Verify visible playback after pressing Play in addition to exercising the editing tools.

## Data integrity and local-first operation

- Default to paired-device access, local processing and read-only library access unless explicitly authorized per library. Exclude protected content, including indirect catalog or preview exposure.
- Use supported Eagle APIs for mutations. Keep the durable edit journal, conflict review and appropriately scoped, idempotent retry behavior. Do not silently overwrite conflicting edits.
- Preserve pairing, signing identity, existing offline data, pending edits, settings and update compatibility. Test upgrades in place and use disposable fixtures for library-write scenarios.
- Isolate Eagle-specific reads and writes where useful so future sources can coexist. Reuse shared viewer components; add abstractions for concrete needs, not speculative rewrites.
- Keep real user data and secrets outside the repository and public artifacts. Restrict Connect to trusted private networks; never expose its LAN service publicly.

## Development and delivery

- The maintainer approves important product and architecture decisions. Implement approved scope with sustainable, testable changes and preserve existing features.
- Keep public materials and technical artifacts in English. Use neutral generated demo media and sanitized feedback examples.
- Verify source versions, relevant automated tests, asset parity and signed artifacts before shipping. Record physical-device acceptance separately from automated verification.
- Maintain the current GitHub documentation along with relevant implementation changes. Follow [development](DEVELOPMENT.md), [releases](RELEASES.md) and [repository instructions](../AGENTS.md).


## Tag and folder management

- Match text and tags independently of capitalization, preserve canonical Eagle spelling and do not silently create case-only duplicate tags.
- Keep groups, ungrouped tags and recorded merged tags distinguishable. Saved-search favorites remain; tag favorites are not exposed in the current UI. Groups do not mutate media assignments. A split assigns all recorded constituent tags to every item currently carrying the merged destination, without historical per-item reconstruction.
- Provide clear, authorized root/subfolder creation and folder editing, a visible parent, and explicit paste-add versus paste-replace actions. Respect protected folders, offline state, conflict detection and current library identity.

- Distinguish local download removal, independent Android Trash and authorized Eagle Move to Trash. Secure Android originals before asking Eagle to move them; allow explicit local restore/permanent deletion without affecting Eagle. Persist per-library sync exclusions, expose explicit re-inclusion, never automatically purge, and never perform undocumented Eagle restoration/deletion or direct library-file mutation.
- Keep the live folder catalog and physical-device hierarchy consistent, including empty folders. Unknown or protected ancestors must not grant access.

- Make download exclusions individually reviewable and reversible within the paired library. Never re-include an active Trash entry; require explicit allowance for permanent local deletions. Separate file accounting from cache cleanup and protect downloaded originals, pending edits and staged signed updates.

## Multi-Library Support · v0.9.0 Beta

Keep live authorization, downloaded media, pending work, organization, hidden items, exclusions and gallery state separate even when two libraries share a host, name or media ID. Accept a populated v0.8.11 upgrade without re-pairing. Reject stale results, never erase data after a failed connection check and require explicit confirmation to disconnect.

## v0.9.1–0.9.4 development

- Keep manual sync within one tap in the gallery. Preserve existing explicit settings. New pairings start in manual mode. Label continuous foreground sync experimental. Automatic events cannot authorize or dispatch imports.
- Stage a private copy and require an explicit destination and approval per file. Manual sync can include approved revisions. Keep draft changes, uncertain receipts and other libraries out of the batch. Check authorization at the desktop and stop on a scope change.
- Show the source of each metadata value, apply fields individually on request and leave original files untouched. Derive read-only statistics from the active authorized catalog or the downloaded offline subset. A preview is not permission to change metadata.
- Preserve the gallery as the default. The optional feed follows the current view, limits media playback to the active item and returns to the original gallery on Back. Timed navigation must require a deliberate start and stop at the end.
