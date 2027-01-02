#!/usr/bin/env bash
# This supplemental control runs before the normal upgrade lanes on a clean AVD.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
pkg=de.eaglemobile.viewer
[[ -z "$(adb shell pm list packages "$pkg")" ]]
apk=apps/mobile-viewer/app/build/outputs/apk
out=test-lab-results/device
tmp=$(mktemp -d)
TMPDIR="$tmp" python3 scripts/ci/video_fixture.py >"$tmp/cert" &
server=$!
trap 'adb reverse --remove tcp:18343 || true; kill "$server" || true; wait "$server" || true; rm -rf "$tmp"' EXIT
adb reverse tcp:18343 tcp:18343
adb install -t "$apk/debug/app-debug.apk"
adb install -t "$apk/androidTest/debug/app-debug-androidTest.apk"
test -s "$tmp/cert"
check() {
    local test=$1
    shift
    timeout 220s adb shell am instrument -w -e class "$pkg.$test" "$@" \
        "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/$test.log"
    grep -Fxq 'OK (1 test)' "$out/$test.log"
}
check VideoTransferTest -e fixtureCert "$(cat "$tmp/cert")"
adb logcat -d -v brief VideoLab:I '*:S' | grep -F 'Reviewed and saved one MP4' | tee "$out/video-control.log"
grep -Fq 'Reviewed and saved one MP4 53848 SHA256 918d62d6574a5fc8ae20ab733f27324e8031b325ae66f754702b278add8155b4' "$out/video-control.log"
check VideoFilesTest -e disposable yes
adb logcat -d -v brief VideoLab:I '*:S' | grep -E 'Document picker com[.]|Files picker verified' | tee -a "$out/video-control.log"
grep -Fq 'Files picker verified 13379 bytes' "$out/video-control.log"
# Keep the synthetic USB catalog out of all upgrade lanes. Use the
# disposable test install here before it is removed, never a user profile.
adb shell am force-stop "$pkg"
(
    python3 -B tools/vision/device_fixture.py > "$out/usb-vision.log" &
    bridge_pid=$!
    record_vision() {
        adb logcat -d -v raw VisionLab:I '*:S' | grep -Ex 'selection|paired|received|included|summary|committed|undo' | tee "$out/vision-stages.log"
    }
    trap 'record_vision || true; kill "$bridge_pid" 2>/dev/null || true' EXIT
    check 'DeviceLabTest#usbVisionOffline'
    record_vision
    diff -u <(printf '%s\n' selection paired received included included included summary committed undo) "$out/vision-stages.log"
    wait "$bridge_pid"
    trap - EXIT
    grep -Fxq 'Matched all six reviewed JPEGs in order at the HTTP test double. No model inference.' "$out/usb-vision.log"
    grep -Fxq 'Connection check loaded only the selected model. Zero images and zero prompts.' "$out/usb-vision.log"
    for shot in ai-availability vision-selection vision-applied; do
        adb exec-out run-as "$pkg" cat "files/$shot.png" > "$out/$shot.png"
        test "$(head -c 8 "$out/$shot.png" | od -An -tx1 | tr -d ' ')" = 89504e470d0a1a0a
    done
)
# This disposable emulator has a virtual hardware keyboard. Exercise touch input as well.
(
    previous=$(adb shell settings get secure show_ime_with_hard_keyboard | tr -d '\r')
    restore_keyboard() {
        if [[ "$previous" == null ]]; then
            adb shell settings delete secure show_ime_with_hard_keyboard
        else
            adb shell settings put secure show_ime_with_hard_keyboard "$previous"
        fi
    }
    trap restore_keyboard EXIT
    adb shell settings put secure show_ime_with_hard_keyboard 1
    check DownloadInputTest
)
adb uninstall "$pkg.test"
adb uninstall "$pkg"
timeout 60s adb shell am wait-for-broadcast-idle
