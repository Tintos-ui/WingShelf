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
