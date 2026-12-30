#!/usr/bin/env bash
# Customize the disposable phone AVD before boot so screenshots reflect the
# native panel size, without stretching or letterboxing a wm size override.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
config="${ANDROID_AVD_HOME:?}/WingShelf_A56.avd/config.ini"
test -f "$config"
# AVD creation can succeed with target=android-0 under old SDK tools. This
# causes repeated SurfaceFlinger crashes before instrumentation can start.
grep '^target=' "$ANDROID_AVD_HOME/WingShelf_A56.ini" | tee -a test-lab-results/device/avd-tools.log
grep -Eq '^target=android-37(\.[0-9]+)?$' "$ANDROID_AVD_HOME/WingShelf_A56.ini"
sed -Ei '/^[[:space:]]*(hw\.lcd\.(width|height|density)|skin\.(name|path))[[:space:]]*=/d' "$config"
cat >> "$config" <<'DISPLAY'

hw.lcd.width=1080
hw.lcd.height=2340
hw.lcd.density=420
skin.name=1080x2340
skin.path=1080x2340
DISPLAY

# The runner waits for boot before invoking android-device.sh. If the guest
# fails to boot, record only fixed counters, never raw system log messages.
(
  for attempt in {1..20}; do
    sleep 8
    if ! timeout 4s adb -s emulator-5554 shell '
      [ "$(getprop ro.kernel.qemu)" = 1 ] || exit 1
      [ "$(getprop sys.boot_completed)" = 1 ] && echo booted && exit 0
      echo surface=$(pidof surfaceflinger | wc -w) system=$(pidof system_server | wc -w)
      logcat -d -b crash -t 150
    ' 2>/dev/null | tr -d '\r' | awk '
      /^booted$/ {print; ready=1}
      /^surface=[0-9]+ system=[0-9]+$/ {print; state=1}
      /hasReadColorBufferDma/ {dma++}
      /SIGABRT/ {aborts++}
      /SIGSEGV/ {segfaults++}
      END {
        if (state) print "dma=" dma+0, "aborts=" aborts+0, "segfaults=" segfaults+0
        if (!state && !ready) exit 1
      }
    '; then
      echo unavailable
    fi
    if grep -qx booted test-lab-results/device/boot.log; then break; fi
  done
) </dev/null >test-lab-results/device/boot.log 2>/dev/null &
