# Releases

Before publishing a Beta, record the [independent Codex review](QUALITY.md#independent-codex-review-before-beta) and follow the [reproducible verification steps](REPRODUCE.md).

The project begins its Git history with the current WingShelf source baseline. Earlier private development milestones are described in the [changelog](../CHANGELOG.md); their historic source archives are not distributed as part of this repository.

## Release conventions

- Each completed release has a version, Git tag (`vX.Y.Z`) and concise English release notes.
- Attach the signed APK, desktop plugin, signed update package, standalone signed manifest and checksums using the exact names in UPDATES.md. Source versions and installable artifacts are separate. Stable uses a normal GitHub release; Beta uses the prerelease flag and a unique newer numeric version and version code.
- Keep package identity, signatures and compatibility checks intact when shipping an upgrade.
- Never commit library media, private signing keys, credentials, personal configuration or production data.
- Under the [maintainer policy](DECISIONS.md#maintainer-policy), the development lead has standing approval to publish an in-scope Beta as a prerelease only after the complete [Test Lab](TEST_LAB.md) run and independent audit pass on the exact SHA to tag, the evidence review is complete and all five assets pass verification with the original signing identities. Missing or failed checks block publication. Stable requires the same checks and separate explicit maintainer approval. Hands-on device testing and community feedback follow publication; ship fixes as patch releases. Keep a verified durable private signing-key backup. See CONTRIBUTING.md for feedback.

See the [development guide](DEVELOPMENT.md) and [update guide](UPDATES.md).

## Verify before publication

1. Inspect the complete `release-review` artifact and all required jobs for the commit to tag. Check the version plan, screenshots, outstanding warnings and release scope. A merge creates a different SHA, so inspect its run too.
2. Build and sign in the trusted release environment. From that same reviewed checkout, with the matching Python and zlib packaging environment, symlink support, Node, OpenSSL, JDK and Android Build Tools 35, run the following command against the five finished files. Use `--channel beta` for prereleases.

```sh
python scripts/ci/verify_release.py /path/to/finished/assets --channel stable
```

3. Require a zero exit and retain the JSON result. This checks exact checksums, update signatures and payloads, original APK signer, application identity, channel, version, alignment and deterministic plugin contents. Repeat the check after any artifact change. The verifier only reads finished files and public verification material. Never upload signing credentials to CI.
4. Record the SHA, reviewed run, audit, verification result and applicable authorization (standing Beta or explicit Stable). For Beta, require the [remote tag and signing receipt gate](REPRODUCE.md#signing-and-publication-handoff) before upload and immediately before publication. Publish only those verified bytes. Keep the remaining real-device checks distinct in the handover.

## Release documentation checklist

For each published version, update the README feature table and current version, [CHANGELOG](../CHANGELOG.md), [project status](PROJECT_STATUS.md), roadmap, in-app release notes and affected technical/user guides. Record the released source/tag and exact automated verification results separately from open device acceptance in [known issues](KNOWN_ISSUES.md). Update requirements, architecture and decisions only when the corresponding durable facts change. Keep the GitHub release assets, signed update manifest and checksums aligned with the published commit.

Documentation-only changes may be integrated on their own reviewed branch without changing software versions, release tags, in-app notes or published artifacts. Follow [the handover workflow](HANDOVER.md) when completing either kind of work.
