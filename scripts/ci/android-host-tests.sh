#!/usr/bin/env bash
# JVM-only tests: real JSON and ZXing, Android SDK stubs after both on the classpath.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$root"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
: "${sdk:?Set ANDROID_HOME to Android SDK 35}"
android="$sdk/platforms/android-35/android.jar"
test -f "$android"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
# Optional pre-fetched dependencies are still checksum-verified.
deps="${HOST_TEST_DEPS_DIR:-$work}"
fetch() {
  local name="$1" url="$2" digest="$3"
  if [[ ! -f "$deps/$name" ]]; then
    local status tmp="$work/$name.part"
    if ! status=$(curl --proto '=https' --fail --silent --show-error --location --retry 3 --write-out '%{http_code}' "$url" -o "$tmp"); then
      # Only rate limiting may select the Google-hosted Maven Central mirror.
      [[ "$status" == 429 && "$url" == https://repo.maven.apache.org/maven2/* ]] || return 1
      echo "Maven Central HTTP 429: verifying $name from the Google mirror" >&2
      curl --proto '=https' --fail --silent --show-error "https://maven-central.storage-download.googleapis.com/maven2/${url#https://repo.maven.apache.org/maven2/}" -o "$tmp"
    fi
    echo "$digest  $tmp" | sha256sum --check --status
    mv "$tmp" "$deps/$name"
  fi
  echo "$digest  $deps/$name" | sha256sum --check
}
fetch json-20240303.jar https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar 3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed
fetch zxing-core-3.5.3.jar https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar 8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82
cp="$deps/json-20240303.jar:$deps/zxing-core-3.5.3.jar:$android"
source_dir=apps/mobile-viewer/app/src/main/java/de/eaglemobile/viewer
sources=(VectorIndex CaptionRevision CaptionSpace CaptionCatalog LibraryDraft ClearFragments Mp4Tracks ImportBreakdown AiReviewGrant People LibraryOpening LocalAiRequest ModelRoute MatroskaInput MediaFormats ImageEdit GifFrames SearchPoster FeedTracks LibraryUpgrade EagleImport LocalLibrary LocalLibraryArchive LocalLibraryOrganization BulkMetadata LibraryLink VideoGif VideoZoom VideoSelection HlsVod DashVod DashReview CaptureSource ByteRange Connection EmbeddedMetadata LibraryRegistry EditJournal GitHubReleases ImportQueue ImportClient InlineEdit LocalTrashStore MetadataSync OfflineStore OrganizationStore SyncClient SyncPolicy StorageUsage TagLibrary UpdateClient VideoRangeSource)
java_sources=()
for name in "${sources[@]}"; do java_sources+=("$source_dir/$name.java"); done
shopt -s nullglob
suites=(apps/mobile-viewer/test/*Test.java)
(( ${#suites[@]} > 0 ))
mkdir "$work/classes"
javac -encoding UTF-8 -cp "$cp" -d "$work/classes" "${java_sources[@]}" "${suites[@]}"
node --input-type=module -e 'import {qrMatrix} from "./plugins/mobile-connect/viewer/connection.mjs"; const url="eaglemobile://pair?host=192.168.150.21&port=41732&code="+"a".repeat(64); console.log(qrMatrix(url).map(row=>row.map(Number).join("")).join("\n"));' > "$work/pair-qr.txt"
failed=0
for suite in "${suites[@]}"; do
  name="$(basename "$suite" .java)"
  args=()
  [[ "$name" != PairQrTest ]] || args+=("$work/pair-qr.txt")
  echo "=== $name ==="
  if java -ea -cp "$work/classes:$cp" "de.eaglemobile.viewer.$name" "${args[@]}"; then
    echo "PASS: $name"
  else
    echo "FAIL: $name"; failed=$((failed+1))
  fi
done
echo "Host Java suites: $(("${#suites[@]}"-failed))/${#suites[@]} passed"
(( failed == 0 ))
