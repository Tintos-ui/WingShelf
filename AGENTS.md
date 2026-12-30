# WingShelf repository guide

WingShelf is an independent, local-first Android media manager and unofficial Eagle Desktop companion. Its motto is **Give your Eagle wings.** The project is MIT-licensed and AI-developed under human product direction.

## Start here

Use the current repository, not a copied conversation or historical handover archive, as the implementation baseline.

1. Check the default branch (`main`), its commit, the latest [release](https://github.com/Tintos-ui/WingShelf/releases/latest), open [issues](https://github.com/Tintos-ui/WingShelf/issues) and relevant pull requests.
2. Read [project status](docs/PROJECT_STATUS.md) and [handover](docs/HANDOVER.md). Open only the additional documents relevant to the task.
3. Treat the maintainer's latest approved decisions as product intent, the source as implementation evidence, and test reports as evidence only for their specific environment. If they disagree, identify the discrepancy before making changes.

| Need | Document |
| --- | --- |
| Product and engineering constraints | [Requirements](docs/REQUIREMENTS.md) |
| Code boundaries and data flow | [Architecture](docs/ARCHITECTURE.md) |
| Build, tests and packaging | [Development](docs/DEVELOPMENT.md), [Test Lab](docs/TEST_LAB.md) |
| Confirmed design and workflow decisions | [Decisions](docs/DECISIONS.md) |
| Open checks and known limits | [Known issues](docs/KNOWN_ISSUES.md) |
| Proposed future scope | [Roadmap](docs/ROADMAP.md) |
| Released changes | [Changelog](CHANGELOG.md) |
| Update and signing rules | [Releases](docs/RELEASES.md), [Updates](docs/UPDATES.md) |

## Working rules

- Discuss and finalize product and UI/UX designs with the maintainer before implementation. Present concrete alternatives and visual mockups for meaningful UI changes when useful. Wait for explicit approval to begin development; approval of a concept or design alone is not permission to modify implementation. Release publication also requires explicit maintainer approval. Keep approved fixes focused and reversible; do not make destructive changes without explicit approval.
- Work from the current `main` on a dedicated branch for the approved release or docs-only task. Review the diff before integration. Do not publish a release or install an unfinished development branch.
- Android is the primary UX surface. Preserve existing behavior, pairing, offline data, pending edits, preferences and signing identities. The canonical shared viewer is `plugins/mobile-connect/viewer/public/`; synchronize its Android copy using `scripts/sync_viewer_assets.py`.
- Use supported Eagle APIs for writes, preserve explicit per-library authorization and conflict handling, and use synthetic/disposable data for testing.
- Keep code, comments, UI, technical identifiers and public documentation in English. German maintainer discussions are welcome.
- Never commit actual library media, private conversation history, credentials, signing keys, pairing details or personal configuration. Follow [SECURITY.md](SECURITY.md) for security reports.

## Development and Testing handover

For each new version, the implementing agent owns the [Test Lab](docs/TEST_LAB.md) version plan, new feature tests and regression coverage. Review feature scenarios from the six perspectives in the Test Lab before implementation; document concrete outcomes and evidence for release-specific coverage. Keep the recurring suite lean by selecting expensive feature-specific device stages in the version plan. Run the entire workflow before presenting a candidate. Verify the exact candidate SHA, the Android 17 reference profile and its device evidence, the full checklist and the independent audit. Inspect the screenshots, performance warnings and changed files against the approved scope. An old green run or a missing result cannot qualify a new build.

Within an approved assignment, diagnose failures, add regression coverage, fix the cause and rerun the complete workflow after each change. Escalate unresolved blockers or decisions outside that scope. Never silently accept a changed baseline, skip a check or grant release approval. Link the reviewed run and long checklist, summarize automated results and unresolved checks, then give only the remaining practical device checks for that version. Keep production signing, explicit publication approval and physical acceptance separate.

## Before finishing

Check the relevant tests and asset synchronization; document exact commands, results, environment and untested behavior. Update only the affected project documents and any linked guides. Distinguish implemented, released, automatically verified and device-accepted features. Use GitHub Issues for actionable, public-safe bugs or work items; use the roadmap for proposed direction. See [handover](docs/HANDOVER.md) for the minimal completion report.

A documentation-only change does not change application versions or the published release. A new software release must follow [the release process](docs/RELEASES.md).
