set -euo pipefail
test "$(adb shell getprop ro.kernel.qemu|tr -d '\r')" = 1
test "$(adb shell getprop ro.build.version.sdk|tr -d '\r')" = 37
adb shell input keyevent 82
adb install tools/accept956/entry/test.apk
timeout 150 adb shell am instrument -w -r de.wingshelf.entrycheck/de.wingshelf.neutralcheck.EntryRun |tee "$RUNNER_TEMP/check.log"
grep 'result=ENTRY_UI_PASS' "$RUNNER_TEMP/check.log"
