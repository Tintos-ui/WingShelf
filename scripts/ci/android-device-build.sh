#!/usr/bin/env bash
# Build the previous version and the candidate with the same disposable debug signer.
set -euo pipefail
cd "$(dirname "$0")/../.."
project=apps/mobile-viewer
out="$PWD/$project/build/device-lab"
mkdir -p "$out"
wrapper="$PWD/$project/gradlew"
echo '498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17  apps/mobile-viewer/gradle/wrapper/gradle-wrapper.jar' | sha256sum -c
current=$(sed -nE 's/^[[:space:]]*versionCode ([0-9]+).*/\1/p' "$project/app/build.gradle")
[[ "$current" =~ ^[0-9]+$ ]]
previous=""
while read -r tag; do
  [[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || continue
  code=$(git show "$tag:$project/app/build.gradle" | sed -nE 's/^[[:space:]]*versionCode ([0-9]+).*/\1/p')
  if [[ "$code" =~ ^[0-9]+$ ]] && (( code < current )); then
    previous="$tag"
    break
  fi
done < <(git tag --merged HEAD --sort=-version:refname)
[[ -n "$previous" ]] || { echo "No previous version tag. Fetch complete release history." >&2; exit 1; }
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
git archive "$previous" "$project" | tar -x -C "$tmp"
previous_args=()
if [[ "${GITHUB_ACTIONS:-}" == true && "$previous" == v0.8.11 ]]; then
  previous_args=(--init-script "$PWD/scripts/ci/previous-central.gradle")
fi
"$wrapper" --no-daemon "${previous_args[@]}" -p "$tmp/$project" :app:assembleDebug :app:assembleDebugAndroidTest
# Gradle omits test dependencies supplied by the target app. Pre-Media3
# builds need the standalone Kotlin runtime bundled in their own test APK.
cp "$tmp/$project/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk" "$out/seed-test.apk"
cp "$tmp/$project/app/build/outputs/apk/debug/app-debug.apk" "$out/previous.apk"
if (( current >= 901 )); then
  # Also test the direct jump from Stable with the same ephemeral signer.
  mkdir "$tmp/stable"
  git archive v0.8.11 "$project" | tar -x -C "$tmp/stable"
  "$wrapper" --no-daemon --init-script "$PWD/scripts/ci/previous-central.gradle" -p "$tmp/stable/$project" :app:assembleDebug
  cp "$tmp/stable/$project/app/build/outputs/apk/debug/app-debug.apk" "$out/stable.apk"
  # Stable has no Kotlin runtime. Use the last pre-Media3 fixture runner
  # verified against Stable, including its saved searches and trash seed.
  # Only this instrumentation APK changes. The target is still v0.8.11.
  if (( current >= 907 )); then
    stable_runner=9bcf81d7ea5981e7d623575c6ae96e767d9ae597
    [[ "$(git rev-parse 'refs/tags/v0.10.3^{commit}')" == "$stable_runner" ]]
    mkdir "$tmp/stable-runner"
    git archive "$stable_runner" "$project" | tar -x -C "$tmp/stable-runner"
    "$wrapper" --no-daemon -p "$tmp/stable-runner/$project" :app:assembleDebugAndroidTest
    cp "$tmp/stable-runner/$project/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk" "$out/stable-seed-test.apk"
  fi
fi
if (( current >= 902 )); then
  # The immediately preceding development build may have no release tag.
  origin=$(PYTHONPATH=scripts/ci python -c 'from lab_report import plan; print(plan()["developmentFrom"])')
  [[ "$origin" =~ ^[0-9a-f]{40}$ ]]
  git merge-base --is-ancestor "$origin" HEAD
  if [[ "$origin" == "$(git rev-parse "$previous^{commit}")" ]]; then
    # The published Beta and prior development build share a commit for this upgrade.
    # Reuse the APK while exercising the two distinct data fixtures separately.
    cp "$out/previous.apk" "$out/development.apk"
  else
    mkdir "$tmp/development"
    git archive "$origin" "$project" | tar -x -C "$tmp/development"
    "$wrapper" --no-daemon -p "$tmp/development/$project" :app:assembleDebug
    cp "$tmp/development/$project/app/build/outputs/apk/debug/app-debug.apk" "$out/development.apk"
  fi
  printf '%s\n' "$origin" > "$out/development-sha"
fi
"$wrapper" --no-daemon -p "$project" :app:assembleDebug :app:assembleDebugAndroidTest
printf '%s\n' "$previous" > "$out/previous-tag"
git rev-parse HEAD > "$out/commit"
