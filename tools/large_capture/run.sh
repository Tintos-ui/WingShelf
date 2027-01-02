#!/usr/bin/env bash
# Offline only. Use pre-fetched host-test dependencies, SDK 35 and JDK 17.
set -euo pipefail
cd "$(dirname "$0")/../.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
deps=${HOST_TEST_DEPS_DIR:?}
cp="$deps/json-20240303.jar:$deps/zxing-core-3.5.3.jar:${ANDROID_HOME:?}/platforms/android-35/android.jar"
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $deps/json-20240303.jar" | sha256sum -c -
echo "8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82  $deps/zxing-core-3.5.3.jar" | sha256sum -c -
javac -encoding UTF-8 -cp "$cp" -sourcepath apps/mobile-viewer/app/src/main/java -d "$work/classes" tools/large_capture/LargeCapture.java
ffmpeg -v error -nostdin -f lavfi -i testsrc2=size=160x96:rate=10 -f lavfi -i sine=frequency=440:sample_rate=48000 \
  -t 150 -c:v libx264 -threads 2 -preset ultrafast -g 16 -bf 0 -sc_threshold 0 -b:v 8000k -maxrate 8000k \
  -minrate 8000k -bufsize 8000k -x264-params nal-hrd=cbr -c:a aac -b:a 64k "$work/source.mp4"
java -ea -Xmx64m -cp "$work/classes:$cp" de.eaglemobile.viewer.LargeCapture "$work"
cmp "$work/source.mp4" "$work/saved.mp4"
ffprobe -v error -show_entries stream=codec_name,duration -of csv "$work/saved.mp4"
ffmpeg -nostdin -v error -xerror -i "$work/saved.mp4" -map 0:v -map 0:a -f null -
echo "PASS byte comparison and AVC/AAC decode"
