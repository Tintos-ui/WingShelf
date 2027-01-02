set -euo pipefail
test -w /dev/kvm
test "$(adb shell getprop ro.kernel.qemu|tr -d '\r')" = 1
test "$(adb shell getprop ro.build.version.sdk|tr -d '\r')" = 37
adb shell getprop ro.build.fingerprint
adb shell getconf PAGE_SIZE
adb shell wm size
apk=apps/mobile-viewer/app/build/outputs/apk
for f in "$apk"/debug/app-debug.apk "$apk"/androidTest/debug/app-debug-androidTest.apk; do
  sha256sum "$f"
  adb install -t "$f"
done
pkg=de.eaglemobile.viewer
adb shell input keyevent 82
adb logcat -c
(
  while true;do
    date -u
    grep -E 'MemAvailable|SwapFree' /proc/meminfo
    cat /sys/fs/cgroup/memory.events 2>/dev/null || :
    ps -C qemu-system-x86_64 -o pid,rss,etime || :
    sleep 10
  done
) & sample=$!
trap 'kill "$sample" || :; timeout 10 adb logcat -d -t 50 ReviewedPage:I AndroidRuntime:E ActivityManager:W lmkd:I "*:S" || :' EXIT
run(){
  local method=$1
  shift
  timeout 480 adb shell am instrument -w -r -e class "$pkg.$method" "$@" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" |tee "$RUNNER_TEMP/last.log"
  grep -F 'OK (1 test)' "$RUNNER_TEMP/last.log"
}
case "$1" in
lifecycle)
  for test in editAcrossSwitch editAcrossRecreation; do
    adb shell pm clear "$pkg"
    adb logcat -c
    run "ReviewedPageTest#$test"
    adb logcat -d -v brief ReviewedPage:I '*:S' > "$RUNNER_TEMP/preview.log"
    if grep -E 'resolver open requested|preview requested' "$RUNNER_TEMP/preview.log";then exit 1;fi
    echo "PASS $test without resolver open or preview request"
  done
  ;;
index)
  run 'DeviceVectorStoreTest#reopenRankDelete'
  run 'CaptionDeviceTest#seedCatalog'
  adb shell am force-stop "$pkg"
  run 'CaptionDeviceTest#afterProcessRestart'
  run 'LocalPreviewTest#draftReview'
  ;;
draft) run 'LocalPreviewTest#draftReview' ;;
selection)
  adb shell am start -W -n "$pkg/.MainActivity"
  adb shell am force-stop "$pkg"
  PYTHONPATH=$PWD/tools/vision python3 -Bu tools/accept956/fixture.py > "$RUNNER_TEMP/fixture.log" & server=$!
  for i in {1..30}; do grep -q Ready "$RUNNER_TEMP/fixture.log" && break; sleep 1;done
  grep -q Ready "$RUNNER_TEMP/fixture.log"
  run 'LocalPreviewTest#libraryPreview'
  wait "$server"
  grep "Fixture host minus guest seconds" "$RUNNER_TEMP/fixture.log"
  grep 'PASS three' "$RUNNER_TEMP/fixture.log"
  ;;
decode)
  run 'DecodeMatrixTest#decode'
  run 'DecodeMatrixTest#mixedBatch'
  run 'DecodeMatrixTest#sparseVideo'
  run 'LocalPreviewTest#sparseReview'
  ;;
page)
  run 'ReviewedPageTest#sharePageToVideo'
  adb shell pm clear "$pkg"
  run 'ReviewedPageTest#optionalMdnSave'
  ;;
trim)
  run 'ReplayTest#longClip' -e fixtureSha "$(cut -d' ' -f1 "$RUNNER_TEMP/source.sha")";;
esac
