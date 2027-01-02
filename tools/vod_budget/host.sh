#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
src=apps/mobile-viewer/app/src/main/java
cp="$HOST_TEST_DEPS_DIR/json-20240303.jar:$HOST_TEST_DEPS_DIR/zxing-core-3.5.3.jar:$ANDROID_HOME/platforms/android-35/android.jar"
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $HOST_TEST_DEPS_DIR/json-20240303.jar" | sha256sum -c --status
echo "8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82  $HOST_TEST_DEPS_DIR/zxing-core-3.5.3.jar" | sha256sum -c --status
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
javac -encoding UTF-8 -cp "$cp" -sourcepath "$src" -d "$classes" tools/vod_budget/VodLab.java apps/mobile-viewer/test/HlsVodTest.java
java -Xmx64m -ea -cp "$classes:$cp" de.eaglemobile.viewer.VodLab "$1"
