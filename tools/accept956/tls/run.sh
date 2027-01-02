set -euo pipefail
test "$(adb shell getprop ro.kernel.qemu|tr -d '\r')" = 1
test "$(adb shell getprop ro.build.version.sdk|tr -d '\r')" = 37
adb shell input keyevent 82
adb install "$RUNNER_TEMP/emulator-tls.apk"
python -u tools/accept956/tls/fixture.py > "$RUNNER_TEMP/legs" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || :; grep -E "^(clock delta seconds -?[0-9]+|certificate age seconds -?[0-9]+|case [a-zA-Z]+|[EMR]0[579] [a-zA-Z_]+|PASS fixed cases)$" "$RUNNER_TEMP/legs" || :' EXIT
for i in {1..120}; do if grep -qx ready "$RUNNER_TEMP/legs";then break;fi;sleep .2;done
grep -qx ready "$RUNNER_TEMP/legs"
adb reverse tcp:49523 tcp:49523
adb reverse tcp:49524 tcp:49524
timeout 155 adb shell am instrument -w -r de.wingshelf.emulatortls/de.wingshelf.neutralcheck.TlsRun > "$RUNNER_TEMP/phase"
grep -E '^INSTRUMENTATION_(STATUS: step|RESULT: result)=' "$RUNNER_TEMP/phase"
grep -q 'result=TLS_DEVICE_PASS' "$RUNNER_TEMP/phase"
wait "$pid"
grep -qx 'PASS fixed cases' "$RUNNER_TEMP/legs"
