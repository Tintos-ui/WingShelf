# WingShelf project status

Reviewed: **2026-12-22** · Released source: [`v0.8.10`](https://github.com/Tintos-ui/WingShelf/tree/v0.8.10) (`6e14d7d5446229d147a48b9ddeb187778d64dc9c`).

## Stable baseline

| Component | Stable version |
| --- | --- |
| Android app | 0.8.10 (versionCode 810) |
| WingShelf Connect | 0.8.10 |

[Independent Trash & Navigation](https://github.com/Tintos-ui/WingShelf/releases/tag/v0.8.10) is the stable release. The original signer, APK, desktop plugin, signed update package, standalone manifest and checksums were verified. The release tag identifies the software baseline; subsequent documentation-only commits do not imply a new version.

## v0.8.11 candidate

The maintainer confirmed that local restore works in the offline library, but restored media are absent from connected All Media in v0.8.10. The candidate adds a local-only overlay for explicitly restored items plus feature-specific scenario coverage in Test Lab. The approved scope also adds Trash search/sort/type filters and detail restoration, per-item/folder/permanent-deletion exclusion management, and a read-only storage overview with safe temporary preview clearing. v0.8.10 remains the stable release until the candidate passes all checks and publication is approved.

## Implemented capabilities

| Area | Coverage |
| --- | --- |
| Android gallery and viewer | Adjustable masonry, organizing/drag, multi-selection, temporary galleries, media wall, fullscreen, swipe, pinch and Fit/Fill; compact selection controls, direct Media Wall action, six settings categories, orientation-specific columns, startup and playback preferences. |
| Media | Images, GIFs, videos, configurable playback and bounded previews. Experimental GIF frame controls have decoder-dependent limits. |
| Library access | Paired-only LAN access, per-library settings, device management and incremental offline media sync; independent local Trash with durable exclusions, playback, restoration and final deletion. |
| Editing | Explicitly authorized metadata edits; durable offline journal, automatic/manual sync, conflict review, bulk tag assignment and additive/replacement tag paste. |
| Search & organization | Live text search including IME composition, case-insensitive tag filters, saved/pinned search profiles, completed-search history and additional file-property filters, recent tag suggestions, direct-tab Tag Manager, visual group editor, bounded merge/split and tag-assignment removal previews, dedicated Folder Manager, live nested folder refresh, local folder colors/icons, Quick Access, customizable shortcuts, and Home navigation. |
| Updates | Independent stable/beta checks, signed packages, guided manual desktop exit/restart, backup and recovery, Android system installer and paired-PC fallback. |

v0.8.10 uses an independent local Android Trash. Secure local media first, request a connected Eagle move only with authorization, and retain durable per-library exclusions. Local restore and permanent deletion never change the desktop Trash. Items moved directly to Eagle Trash are not imported. No automatic purge. See [CHANGELOG](../CHANGELOG.md) for all changes.

## Verification

- Exact released commit: [Test Lab run 50929483675](https://github.com/Tintos-ui/WingShelf/actions/runs/50929483675), all seven jobs passed. The [full checklist and independent evidence audit](https://github.com/Tintos-ui/WingShelf/actions/runs/50929483675/artifacts/17493921686) confirm 205 entries, 132 Node tests, nine Java suites, 19 audit tests, eight browser flows, six visual comparisons, both Android API 34/35 scenarios and performance checks. The API 34 job passed on retry after an external Maven download rate limit. API 35 teardown-only renderer warning was reviewed; all interaction tests passed.
- Both emulators upgraded from v0.8.9 to v0.8.10 using the lab signing identity, with pairing, retained data and offline Trash scenarios. Browser and emulator screenshots reviewed, including landscape settings; no performance warnings. This does not substitute for real Eagle, physical Android or production-signed upgrade acceptance.
- Original APK signer, application identity, version/code, alignment, all four payload checksums, desktop verification, deterministic plugin rebuild and signed manifest/package checks passed via `scripts/ci/verify_release.py --channel stable`. All five uploaded GitHub asset digests match the verified bytes. The exact already-tested commit was fast-forwarded into main and tagged without a source change.

## Next focus

- Complete the short [physical acceptance](KNOWN_ISSUES.md) with disposable media: live connected moves, local thumbnails/playback, offline moves, restoration/deletion, reconnect exclusions, actual phone settings and updates. Keep [#9](https://github.com/Tintos-ui/WingShelf/issues/9) open until physical-device confirmation.
- Multi-Library Support is the planned v0.9.0 milestone; finalize design and obtain explicit development approval before implementation.
- Continue [open issues](https://github.com/Tintos-ui/WingShelf/issues) and [pull requests](https://github.com/Tintos-ui/WingShelf/pulls).

## Development infrastructure

[WingShelf Test Lab](TEST_LAB.md) runs builds, host tests, Virtual Eagle, Playwright visual and functional checks, two Android upgrade and WebView scenarios, performance comparisons and a separate evidence audit. Use the exact [Actions run](https://github.com/Tintos-ui/WingShelf/actions/workflows/test-lab.yml) and its `release-review` artifact for handover. Production signing and physical-device acceptance remain separate.
