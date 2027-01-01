#!/usr/bin/env bash
# Browser preflight only. Never use an existing profile, sign in or sideload an unsigned XPI.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
[[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == 37 ]]
[[ "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" == x86_64 ]]
[[ -z "$(adb shell pm list packages org.mozilla.firefox)" ]]
[[ -z "$(adb shell pm list packages de.eaglemobile.viewer)" ]]
apk="$RUNNER_TEMP/firefox.apk"
curl --max-time 180 --retry 1 --proto '=https' --fail --silent --show-error -o "$apk" 'https://archive.mozilla.org/pub/fenix/releases/153.0/android/fenix-153.0-android-x86_64/fenix-153.0.multi.android-x86_64.apk'
sha=621be079eae270decc912fd4b8066a063be7e2357b8a286ae5c3afaac7c514df
cert=a78b62a5165b4494b2fead9e76a280d22d937fee6251aece599446b2ea319b04
printf '%s  %s\n' "$sha" "$apk" | sha256sum --check
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs "$apk" | grep -Fx "Signer #1 certificate SHA-256 digest: $cert"
adb install "$apk"
adb install -t apps/mobile-viewer/app/build/outputs/apk/debug/app-debug.apk
adb shell dumpsys package org.mozilla.firefox | grep -F 'versionName=153.0'
adb shell dumpsys package de.eaglemobile.viewer | grep -F 'versionName=0.10.50'
adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n org.mozilla.firefox/.App
sleep 12
adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp" || true
adb shell uiautomator dump /sdcard/browser-check.xml
adb exec-out cat /sdcard/browser-check.xml | python -c '
from xml.etree.ElementTree import parse
import sys
nodes=[n for n in parse(sys.stdin).iter("node") if n.get("package")=="org.mozilla.firefox"]
assert nodes, "No visible Firefox activity"
print("API 37 Firefox app UI visible. No XPI or browser handoff attempted.")'
status=0
python -u scripts/spikes/files_share.py || status=1
python -u scripts/spikes/firefox_share.py || status=1
python -u scripts/spikes/browser_links.py || status=1
exit "$status"
