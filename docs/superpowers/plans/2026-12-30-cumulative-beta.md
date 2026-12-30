# Cumulative Beta implementation plan

**Goal** Deliver a single reviewable Beta from c08fcbd. Preserve v0.10.4 signing, local data, queue ownership and supported interfaces. Keep partial experiments out of release builds.

**Architecture** Reuse active-tab MV3 capture, reviewed Android imports, native on-device editing, shared viewer modules and existing per-library filters. Keep review before writes. No background data collection. Features are independent branches, integrated only on a development branch until verified.

## Test-first slices

For each slice add a failing behavioral test, implement the smallest complete user path, rerun targeted and neighboring suites, review permission, interruption and rollback boundaries, then inspect the integrated entry point.

- [ ] Capture. Exercise apps/browser-capture popup against synthetic pages with mixed sizes, lazy loading and duplicates. Filter, select, manually collect, review and share public links. Reuse the Android library picker and per-host preview. Verify cancellation, partial retries and denied inputs. Package deterministic unsigned XPI. Gate screenshots on mobile API evidence, real installation on Mozilla signing and site claims on permitted fixtures. Reject protected or split streams pending safe local mux feasibility.
- [ ] Editing. Exercise Video tools with synthetic tracks, precise ranges, timestamp thumbnails, bounded longer GIFs, progress, cancellation and visible export. Check frames and trim timestamps, playable audio and unchanged originals. Gate larger resampling on resource measurements. No model downloads.
- [ ] Feed. Start from existing filtered gallery. Test profile scope, playlist selection via Android picker, missing grants, shuffle, looping, focus loss, disconnect, video priority and release on exit. Use synthetic sound only. Gate automatic timing on observable playback states.
- [ ] Discovery and organization. Test viewer recommendations and manual search handoff without implicit uploads. Verify deterministic suggestions, rename previews, missing-field filters and explicit batch confirmation in a disposable library. Reuse existing catalog operations.
- [ ] Navigation. Reproduce Back in picker, separate management, simplify settings and preserve accessible feed navigation. Verify gesture conflicts, haptic settings and rotation.
- [ ] Secondary slices. Check EXIF-aware image transforms and independent output. Bound local visual similarity by library and budget without automatic deletion. Reuse existing filters and history for inbox actions.
- [ ] Integration. Sync viewer assets, run npm test, Android host and browser suites, check version plan and six perspectives. Require exact-SHA Test Lab, evidence review and independent Codex review. Keep actual phone, Firefox and real host results separate. Hand off only audited inputs for local signing.

## Additional acceptance cases

- Bind named video markers to the original and library. Seek after reopen and export a timestamped contact sheet from the timeline decoder.
- Compare color samples only from bounded authorized local previews. Keep visual matches separate from exact duplicates.
- Store tag, folder and rating presets per library. Require preview and explicit confirmation for every application.
- Attribute suggested title, description and source to the reviewed public page. No implicit lookups.
- Keep image annotations on a separate layer until the user explicitly exports a derivative.
