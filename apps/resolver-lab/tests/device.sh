#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
prop() { adb shell getprop "$1" | tr -d '\r'; }
test "$(prop ro.build.version.sdk)" = 37
test "$(prop ro.product.cpu.abi)" = x86_64
pages=$(adb shell getconf PAGE_SIZE | tr -d '\r')
echo "API 37 x86_64 page size $pages"
test "$pages" = 16384
adb install evidence/x86_64.apk
adb install evidence/x86_64-test.apk
result=$(timeout 100 adb shell am instrument -w -r lab.resolver.test/de.eaglemobile.viewer.ResolverTest | tr -d '\r')
echo "$result"
grep -Fxq 'INSTRUMENTATION_RESULT: review=PASS resolver and joined AVC/AAC' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: pages=16384' <<<"$result"
grep -Exq 'INSTRUMENTATION_RESULT: samples=AVC=96 AAC=37[56] cancel=clean' <<<"$result"
grep -Fxq 'INSTRUMENTATION_CODE: -1' <<<"$result"
timeout 155 python3.13 -I -S tests/https_review.py

# Additional Android-only test. No ADB media payloads, host downloads or network bridge.
wheel="$RUNNER_TEMP/engine.whl"
../mobile-viewer/gradlew -p "$PWD" --offline --no-daemon --max-workers=2 -Pabi=x86_64 -PnativeFixture=true -Pwheel="$wheel" assembleDebug assembleDebugAndroidTest
mkdir -p evidence/native
cp build/outputs/apk/debug/*.apk evidence/native/x86_64.apk
cp build/outputs/apk/androidTest/debug/*.apk evidence/native/x86_64-test.apk
export PATH="$ANDROID_HOME/build-tools/35.0.0:$PATH"
python3.13 -I tests/check_apk.py "$wheel" --native-fixture evidence/native/x86_64.apk
adb install -r evidence/native/x86_64.apk
adb install -r evidence/native/x86_64-test.apk
result=$(timeout 220 adb shell am instrument -w -r -e selected yes -e preview dash-0+1 -e save yes lab.resolver.test/de.eaglemobile.viewer.NetworkTest | tr -d '\r')
echo "$result"
grep -Fxq 'INSTRUMENTATION_RESULT: network=PASS Android HTTPS to saved MP4' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: cancel=2 metadata 0 segments 0 rows 0 staging files' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: requests=8 GET 66390 bytes' <<<"$result"
grep -Eq '^INSTRUMENTATION_RESULT: saved=1 row 0 staging files [0-9]+ bytes sha256=[a-f0-9]{64}$' <<<"$result"
grep -Fxq 'INSTRUMENTATION_CODE: -1' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: direct=1 GET cancelled after preview 0 rows 0 staging files' <<<"$result"
grep -Fxq 'INSTRUMENTATION_RESULT: mdn=2 GET 1 row 1128375 bytes sha256=0cd83d944a6ca7822b4a8306cecc60a36e859b041f6702c6a1ad9ead78924451' <<<"$result"
