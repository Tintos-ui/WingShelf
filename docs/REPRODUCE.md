# Linux Beta verification

Use a trusted Linux x86_64 host with symlinks, glibc 2.28+, Bash, Git, curl, GNU coreutils, tar, xz, unzip, GCC, make, OpenSSL 3 and development headers for OpenSSL and zlib 1.3.1. Respect the Android SDK license. No administrator access is needed. Use a private workspace without spaces. Review the [download pins](../scripts/quality/bootstrap.sh) before running. An optional absolute `WS_CACHE` directory can supply the same archives by file name. Every archive is checked before extraction.

## Build a comparison copy

Start from the reviewed tooling checkout. Set `sha` to the approved full candidate commit and `run` to its successful [Test Lab](TEST_LAB.md) run ID. Use fresh sibling directories. Run the following blocks in one Bash session.

```bash
set -euo pipefail
repo=$PWD
work=$(dirname "$repo")
: "${sha:?full commit}" "${run:?run ID}"
bash scripts/quality/bootstrap.sh "$work/ws-tools"
source "$work/ws-tools/activate"
python -m unittest discover -s scripts/quality
git fetch origin --tags
git worktree add --detach "$work/candidate" "$sha"
cd "$work/candidate"
python scripts/sync_viewer_assets.py --check
python scripts/ci/check_versions.py
python -m unittest discover -s scripts/ci
npm --prefix plugins/mobile-connect test
python scripts/package_plugin.py
(cd apps/mobile-viewer && gradle --no-daemon :app:assembleRelease)
```

Reuse the activation file for later sessions. The installer pins Temurin 17.0.21.1, SDK 35, Build Tools 34 and 35, Gradle 8.9, Node 24.24.0, CPython 3.12.8 and Pillow 11.2.1. Keep Gradle aligned with the wrapper. The first Android build needs access to the project's Maven repositories. Use offline mode only with a populated trusted cache. Record host and tool versions, including OpenSSL and zlib. Rebuild in a fresh directory when changing pins.

## Verify the original run

Use GitHub Actions to download the original ZIPs from that run into `$work/archives` before expiration. Preserve the exact bytes and names, including the .zip extension for core-verification, android-verification, browser, device-37, performance and release-review. Do not repackage extracted folders. Use a successful first attempt on push or manual dispatch. A mixed rerun needs a fresh complete run.

For a pending release, first confirm reviewed fast-forward integration at exactly the tested SHA on release/beta with the version tag absent. Never force a ref. A different SHA requires fresh evidence. For historical replay only, append `--published` to the evidence command to require the exact published tag instead. Example [run 52827882119](https://github.com/Tintos-ui/WingShelf/actions/runs/52827882119) used `bc95912af7eff4f2dbf1f9713612527ff232fee5`.

```bash
out="$work/evidence-$run"
python "$repo/scripts/quality/evidence.py" "$sha" "$run" "$work/archives" "$out"
v=$(node -p "require('./plugins/mobile-connect/manifest.json').version")
apk=apps/mobile-viewer/app/build/outputs/apk/release/app-release-unsigned.apk
plugin=dist/WingShelf-Connect-v$v.eagleplugin
cmp "$apk" "$out/android-verification/$apk"
cmp "$plugin" "$out/core-verification/$plugin"
```

Stop on mismatch. Review provenance.json, the original release-review checklist, rechecked audit, screenshots, performance warnings, diff and [independent review](QUALITY.md). The script checks public GitHub run, job and artifact metadata, validates ZIP digests and repeats the candidate audit. It cannot replace visual inspection. Review any future changes to job names, archive layout or profile explicitly.

## Signing and publication handoff

Transfer only the two verified CI inputs above to the existing trusted local signing process. Compare SHA-256 on receipt. Keep all signing material local. Return only the five public assets in a fresh directory. Verify the transfer digest separately and reject extra files, links and unsafe paths before extraction.

```bash
assets="$work/assets"
(cd "$assets" && sha256sum -- * > "$out/local.sha256")
python scripts/ci/verify_release.py "$assets" --channel beta > "$out/verified.json"
git ls-remote https://github.com/Tintos-ui/WingShelf.git refs/heads/release/beta "refs/tags/v$v"
```

Require exactly WingShelf-vX.Y.Z.apk, WingShelf-Connect-vX.Y.Z.eagleplugin, WingShelf-vX.Y.Z.emcupdate, WingShelf-vX.Y.Z.update.json and SHA256SUMS.txt with the actual version. Inspect the verifier result and require only the exact Beta head in the ref output. Recheck immediately before publication.

Follow [release authority and signing rules](RELEASES.md). Use the official GitHub browser session with repository release rights. If needed, hand private login control to the maintainer and wait for control to return. Never exchange credentials or codes in chat. Prepare a prerelease draft targeting the tested commit, attach exactly the five checked files and verify names, sizes, target, hashes where available and prerelease selection. Never select Latest. Stop on ambiguity or a moved ref.

After authorized publication, check the peeled tag against the SHA and the public release API for draft=false, prerelease=true and exactly five uploaded assets. Match every API digest to local.sha256. Download all five to a new public directory, then run:

```bash
(cd "$work/public" && sha256sum -c "$out/local.sha256")
python scripts/ci/verify_release.py "$work/public" --channel beta
curl -q -fsS 'https://api.github.com/repos/Tintos-ui/WingShelf/releases?per_page=100' > "$out/releases.json"
node - "$out/releases.json" <<'JS'
const {selectRelease} = require('./plugins/mobile-connect/js/updates.cjs')
for (const channel of ['stable', 'beta'])
  console.log(channel, selectRelease(require(process.argv[2]), '0.0.0', channel))
JS
```

Require the expected Stable and Beta versions, channels and matching update and manifest asset IDs. Keep physical Galaxy A56 and real Eagle acceptance separate.
