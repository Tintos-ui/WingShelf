#!/usr/bin/env bash
# Run only on a fresh, disposable Android emulator. Never overwrite an installed app.
set -euo pipefail
if [[ "${GITHUB_ACTIONS:-}" != true || "${RUNNER_ENVIRONMENT:-}" != github-hosted ]]; then
  echo "This test requires a disposable GitHub-hosted runner." >&2
  exit 1
fi
cd "$(dirname "$0")/../.."
pkg=de.eaglemobile.viewer
project=apps/mobile-viewer
build="$project/build/device-lab"
apk="$project/app/build/outputs/apk"
out=test-lab-results/device
mkdir -p "$out"
rm -f "$out/device.json" "$out/failed.png"
sha=$(git rev-parse HEAD)
# Each lane gets a fresh hosted AVD. Never split a seeded upgrade or
# transfer mutable emulator state between jobs.
lane=${1:-all}
case "$lane" in
  controls)
    [[ "$GITHUB_JOB" == android && "$sha" == "$GITHUB_SHA" ]]
    [[ "$(<"$build/control-commit")" == "$sha" ]]
    ;;
  upgrades|all)
    if [[ "$lane" == upgrades ]]; then [[ "$GITHUB_JOB" == device && "$sha" == "$GITHUB_SHA" ]]; fi
    if [[ ! -s "$build/commit" ]] || [[ "$(cat "$build/commit")" != "$sha" ]]; then
      bash scripts/ci/android-device-build.sh
    fi
    previous=$(cat "$build/previous-tag")
    ;;
  *) exit 1 ;;
esac
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || { echo "Disposable emulator required"; exit 1; }
installed=$(adb shell pm list packages "$pkg")
[[ -z "$installed" ]] || { echo "WingShelf is already installed. Use a clean AVD."; exit 1; }
profile=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
[[ "$profile" == 37 ]] || { echo "Android 17 emulator required"; exit 1; }
# Record only public runtime properties. The audit checks the booted device
# independently of the AVD configuration and the name of the artifact.
{
  echo "API: $profile"
  echo "Release: $(adb shell getprop ro.build.version.release)"
  echo "ABI: $(adb shell getprop ro.product.cpu.abi)"
  adb shell wm size
  adb shell wm density
} | tr -d '\r' | tee "$out/display.log"
grep -Fxq 'Physical size: 1080x2340' "$out/display.log"
grep -Fxq 'Physical density: 420' "$out/display.log"
grep '^Pkg.Revision' "$ANDROID_HOME/emulator/source.properties" > "$out/emulator-version.log"
# A fresh emulator otherwise shows a system tutorial over the first immersive gesture.
adb shell settings put secure immersive_mode_confirmations confirmed
# Wait for first-boot services before installing the app. A restarted font
# provider can kill clients. Do not retry failed instrumentation stages.
timeout 150s adb shell 'set -e
  previous=""
  stable=0
  while true; do
    current=$(pidof com.google.android.gms.persistent || true)
    if [ -n "$current" ] && [ "$current" = "$previous" ]; then
      stable=$((stable+1))
    else
      stable=0
    fi
    previous=$current
    read -r uptime rest < /proc/uptime
    if [ "${uptime%%.*}" -ge 120 ] || { [ "${uptime%%.*}" -ge 60 ] && [ "$stable" -ge 4 ]; }; then
      break
    fi
    sleep 3
  done'
tmp=$(mktemp -d)
server=
secondary=
app_uid=
feed_trace=
app_trace=
filter_pid=
bridge_pid=
stream_pid=
stop_server() {
  if [[ -n "$secondary" ]]; then
    kill -TERM "$secondary"
    wait "$secondary"
    secondary=
  fi
  if [[ -n "$server" ]]; then
    kill -TERM "$server"
    wait "$server"
    server=
  fi
}
sanitize() {
  sed -E 's#(https?|eaglemobile)://[^[:space:]]+#<url>#g; s/[a-zA-Z0-9_-]{30,}/<redacted>/g; s/[0-9]{6,}/<number>/g; /[Aa]uthorization|[Bb]earer|[Tt]oken|[Cc]ookie/d'
}
cleanup() {
  local status=$?
  set +e
  if [[ -n "$feed_trace" ]]; then
    kill "$feed_trace" 2>/dev/null
    wait "$feed_trace" 2>/dev/null
  fi
  if [[ -n "$app_trace" ]]; then
    # Drain the sanitized stream before uploading. A disconnected reader is
    # missing evidence, even when instrumentation itself reported success.
    kill "$app_trace" 2>/dev/null || status=1
    wait "$app_trace" 2>/dev/null || :
    wait "$filter_pid" || status=1
  fi
  if [[ -n "$stream_pid" ]]; then kill "$stream_pid" 2>/dev/null || :; fi
  if [[ -n "$bridge_pid" ]]; then kill "$bridge_pid" 2>/dev/null || :; fi
  stop_server
  rm -rf "$tmp"
  # A lost emulator leaves adb logcat waiting for a new device indefinitely.
  # Fail the job and keep the stage logs already collected on the runner.
  if ! timeout 10s adb get-state 2>/dev/null | grep -qx device; then
    {
      echo "Emulator unavailable during cleanup"
      grep -E '^(MemAvailable|SwapFree):' /proc/meminfo
      if [[ -r /sys/fs/cgroup/memory.events ]]; then
        grep -E '^(oom|oom_kill) ' /sys/fs/cgroup/memory.events
      fi
    } | tee "$out/device-unavailable.log" >&2
    exit 1
  fi
  if [[ -z "$app_trace" && "$app_uid" =~ ^[0-9]+$ ]]; then
    adb logcat --uid="$app_uid" -d -v brief AndroidRuntime:E chromium:E WingShelfViewer:I TestRunner:I '*:S' | sanitize > "$out/logcat.log"
  fi
  if (( status != 0 )); then
    # A terminated instrumentation process can leave only "Process crashed".
    # Retain numeric exit reasons and app-specific native crash diagnostics
    # without environment variables, Intent data or unrelated system logs.
    adb shell dumpsys activity exit-info "$pkg" | \
      sed -nE 's/.*reason=([0-9]+) \(([^)]+)\).*status=([0-9]+).*/reason=\1 (\2) status=\3/p' > "$out/exit-reasons.log"
    adb logcat -b events -d -v brief am_kill:I am_proc_died:I am_crash:I am_anr:I '*:S' | \
      grep -F "$pkg" | sanitize > "$out/app-events.log"
    if [[ "$app_uid" =~ ^[0-9]+$ ]]; then
      adb logcat --uid="$app_uid" -b crash -d -v brief | sanitize > "$out/app-crash.log"
    fi
    adb exec-out run-as "$pkg" cat files/failed.png > "$out/failed.png"
    is_png "$out/failed.png" || adb exec-out screencap -p > "$out/failed.png"
    is_png "$out/failed.png" || rm -f "$out/failed.png"
  fi
  exit "$status"
}
trap cleanup EXIT
instrument() {
  local stage=$1 log=${2:-$1}
  echo "Running Android API $profile stage $stage"
  if [[ "$stage" == feedConnected ]]; then
    # Keep only fixed, app-owned stage markers on the host if ADB disconnects.
    adb logcat --uid="$app_uid" -v raw WingShelfLab:I '*:S' > >(
      grep --line-buffered -Ex 'feed (menu|image|landscape|portrait|gif|selected|playing|presented|capture|video|advance|return)' > "$out/feed-progress.log"
    ) 2>/dev/null &
    feed_trace=$!
  fi
  # Standalone covers the complete local workflow, including cold and warm
  # Android shares. Bound the aggregate stage separately on slower runners.
  # Individual UI deadlines and the overall job timeout remain unchanged.
  local watchdog=240s
  if [[ "$stage" == standaloneOffline ]]; then watchdog=600s; fi
  timeout "$watchdog" adb shell am instrument -w -e class "$pkg.DeviceLabTest#$stage" \
    "$pkg.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | sanitize | tee "$out/$log.log"
  # am instrument also returns exit status zero on assertion failure.
  grep -Eq '^OK \(1 test\)' "$out/$log.log"
  if [[ -n "$app_trace" ]]; then
    # A separate snapshot before the next activity can evict this runner's
    # final records. Never splice records into the required continuous trace.
    timeout 10s adb logcat --uid="$app_uid" -d -v brief TestRunner:I '*:S' |
      sanitize | sed -nE '/^I\/TestRunner\( *[0-9]+\): (run started:|started:|finished:|run finished:)/p' \
      > "$out/runner-$stage.log"
  fi
}
is_png() {
  test "$(head -c 8 "$1" | od -An -tx1 | tr -d ' ')" = 89504e470d0a1a0a
}
capture() {
  adb exec-out run-as "$pkg" cat "files/$1.png" > "$out/$1.png"
  is_png "$out/$1.png"
}
version_code() {
  adb shell dumpsys package "$pkg" | sed -nE 's/.*versionCode=([0-9]+).*/\1/p' | sort -u
}

extra=$(PYTHONPATH=scripts/ci python -c 'from lab_report import plan, extra_stages; import json; print(json.dumps(extra_stages(plan())))')
upgrade() {
  local source=$1 seed_log=$2
  adb install -t "$source"
  app_uid=$(adb shell pm list packages -U "$pkg" | tr -d '\r' | awk -v pkg="package:$pkg" '$1==pkg {sub(/^uid:/, "", $2); print $2}')
  [[ "$app_uid" =~ ^[0-9]+$ ]] || { echo "Could not determine WingShelf UID"; exit 1; }
  old_version=$(version_code)
  if [[ "$seed_log" == seedPrevious ]]; then
    local installed_path installed_hash
    installed_path=$(adb shell pm path "$pkg" | tr -d '\r' | sed -n 's/^package://p')
    [[ "$installed_path" == /data/app/*/base.apk ]]
    installed_hash=$(adb exec-out cat "$installed_path" | sha256sum | cut -d ' ' -f1)
    python scripts/ci/predecessor.py "$current" "$source" "$installed_hash" > "$out/predecessor.json"
  fi
  if [[ "$seed_log" == stable-seed ]] && (( current >= 907 )); then
    adb install -t "$build/stable-seed-test.apk"
  else
    adb install -t "$build/seed-test.apk"
  fi
  node plugins/mobile-connect/viewer/test/virtual-eagle.mjs --android > "$tmp/server.json" &
  server=$!
  for _ in {1..120}; do
    if grep -q '}$' "$tmp/server.json" 2>/dev/null; then break; fi
    kill -0 "$server"
    sleep 0.25
  done
  # Keep the disposable pairing code out of CLI arguments, logs and artifacts.
  node -p 'require(process.argv[1]).pairUrl' "$tmp/server.json" | \
    adb shell -T "run-as $pkg sh -c 'mkdir -p files && cat > files/lab-pair'"
  # Prepare release-only data with the old APK, before the in-place upgrade.
  if [[ "$extra" == *'"multiLibraryConnected"'* || "$seed_log" == stable-seed ]]; then
    adb shell run-as "$pkg" touch files/lab-library-seed
  fi
  if [[ "$seed_log" == development-seed ]]; then
    adb shell run-as "$pkg" touch files/lab-development-seed
  fi
  if [[ "$seed_log" == seedPrevious ]]; then
    # Long media runs can evict earlier results from Android's ring buffer.
    # Capture this installation only. Preserve the original tag and UID filters.
    mkfifo "$tmp/app-trace"
    sanitize < "$tmp/app-trace" > "$out/logcat.log" &
    filter_pid=$!
    adb logcat --uid="$app_uid" -v brief AndroidRuntime:E chromium:E WingShelfViewer:I TestRunner:I '*:S' > "$tmp/app-trace" &
    app_trace=$!
  fi
  instrument seedPrevious "$seed_log"
  adb shell am force-stop "$pkg"
  adb install -r -t "$apk/debug/app-debug.apk"
  # Only the seed runs with the prior runner. All assertions after the
  # in-place upgrade must execute from the candidate instrumentation APK.
  adb install -r -t "$apk/androidTest/debug/app-debug-androidTest.apk"
  new_version=$(version_code)
  [[ "$old_version" =~ ^[0-9]+$ && "$new_version" =~ ^[0-9]+$ ]] && (( new_version > old_version )) || {
    echo "Android version code did not increase"
    exit 1
  }
}
current=$(sed -nE 's/^[[:space:]]*versionCode ([0-9]+).*/\1/p' "$project/app/build.gradle")
direct_upgrade() {
  local lane=$1 origin=$2 expected=$3 stage=$4
  upgrade "$build/$lane.apk" "$lane-seed"
  [[ "$old_version" == "$expected" && "$new_version" == "$current" ]]
  instrument "$stage"
  adb shell am force-stop "$pkg"
  stop_server
  adb logcat --uid="$app_uid" -d -v brief AndroidRuntime:E chromium:E WingShelfViewer:I TestRunner:I '*:S' | sanitize > "$out/$lane-logcat.log"
  printf '{"sha":"%s","profile":"%s","upgradeFrom":"%s","oldVersion":"%s","newVersion":"%s"}\n' \
    "$sha" "$profile" "$origin" "$old_version" "$new_version" > "$out/$lane-upgrade.json"
  # Only remove the two synthetic debug packages installed by this script.
  [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 && -z "$installed" ]]
  [[ "$(adb shell pm list packages -U "$pkg" | tr -d '\r' | awk -v pkg="package:$pkg" '$1==pkg {sub(/^uid:/, "", $2); print $2}')" == "$app_uid" ]]
  adb uninstall "$pkg.test"
  adb uninstall "$pkg"
  # Each lane immediately reuses the same package names. Drain removal
  # broadcasts before reinstalling so late cleanup cannot race the next seed.
  # Never retry a failed stage or reuse an installed package.
  timeout 60s adb shell am wait-for-broadcast-idle
  [[ -z "$(adb shell pm list packages "$pkg")" ]]
  app_uid=
}
if [[ "$lane" != upgrades ]] && (( current >= 944 )); then
  bash scripts/spikes/video-control.sh
  bash scripts/spikes/firefox-android.sh | tee "$out/firefox-control.log"
  adb uninstall org.mozilla.firefox
  adb uninstall "$pkg"
  timeout 60s adb shell am wait-for-broadcast-idle
  [[ -z "$(adb shell pm list packages "$pkg")" ]]
fi
if [[ "$lane" == controls ]]; then
  printf '%s\n' "$sha" > "$out/controls.sha"
  exit 0
fi
if (( current >= 901 )); then
  direct_upgrade stable v0.8.11 811 directStableUpgrade
fi
if (( current >= 902 )); then
  direct_upgrade development "$(cat "$build/development-sha")" "$((current - 1))" directDevelopmentUpgrade
fi
upgrade "$build/previous.apk" seedPrevious
instrument upgradedLive
# The approved release plan may request additional focused device scenarios.
run_extra() {
  local phase=$1 stage
  local -a stages=()
  # Read the complete list before invoking adb: its shell can consume stdin
  # and silently eat subsequent stage names if it runs inside a read loop.
  mapfile -t stages < <(node -e 'for(const e of JSON.parse(process.argv[1]))if(e.phase===process.argv[2])console.log(e.stage)' "$extra" "$phase")
  for stage in "${stages[@]}"; do
    [[ -n "$stage" ]] || continue
    adb shell am force-stop "$pkg" </dev/null
    if [[ "$stage" == multiLibraryConnected ]]; then
      # Use a second, read-only Connect endpoint with overlapping item IDs.
      # Issue its short-lived code just before Android needs it.
      node plugins/mobile-connect/viewer/test/virtual-eagle.mjs --android --secondary > "$tmp/second.json" &
      secondary=$!
      for _ in {1..120}; do
        if grep -q '}$' "$tmp/second.json" 2>/dev/null; then break; fi
        kill -0 "$secondary"
        sleep 0.25
      done
      node -p 'require(process.argv[1]).pairUrl' "$tmp/second.json" | \
        adb shell -T "run-as $pkg sh -c 'cat > files/lab-secondary'"
    fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 936 )); then
      python scripts/ci/bridge_fixture.py > "$out/bridge.log" &
      bridge_pid=$!
    fi
    if [[ "$stage" == captureRestoreOffline ]]; then
        python scripts/ci/stream_fixture.py > "$out/stream.log" &
        stream_pid=$!
    fi
    instrument "$stage" </dev/null
    if [[ -n "$bridge_pid" ]]; then
      wait "$bridge_pid"
      bridge_pid=
      capture paired-runner
      capture labels-combine
      capture people-merge
      capture saved-combination
      if (( current >= 939 )); then capture jpeg-review; fi
      if (( current >= 948 )); then capture profile-resume; fi
      if (( current >= 952 )); then capture mp4-audio; capture mp4-silent; capture editor-frames; capture editor-trim; fi
      if (( current == 952 )); then capture video-download; fi
      if (( current >= 951 && current < 953 )); then capture rich-import; fi
      if (( current >= 954 )); then capture feed-fixed; fi
      if (( current >= 950 )); then capture feed-selected; fi
      if (( current >= 947 )); then capture note-review; fi
      if (( current >= 946 )); then capture rolling-search; fi
      if (( current >= 944 )); then capture people-batch-landscape; fi
      if (( current >= 943 )); then capture people-batch; fi
      if (( current >= 942 )); then capture crop-position; fi
      if (( current >= 941 )); then capture gif-ready; capture gif-saved; fi
    fi
    if [[ "$stage" == captureRestoreOffline ]]; then
      wait "$stream_pid"
      stream_pid=
      capture video-quality
      capture video-split
      capture capture-retry
      capture video-download
      capture rich-import
      capture labels-restore
      adb exec-out run-as "$pkg" cat files/split-timing.txt > "$out/split-timing.txt"
    fi
    if [[ "$stage" == localTrashConnected ]]; then capture connected-restore; fi
    if [[ "$stage" == localAiConnected ]]; then capture local-ai; fi
    if [[ "$stage" == localAiConnected ]] && (( current >= 927 )); then capture reviewed-images; fi
    if [[ "$stage" == localAiConnected ]] && (( current >= 915 )); then capture library-picker; capture touch-response; fi
    if [[ "$stage" == managementConnected ]]; then capture exclusions; capture storage; fi
    if [[ "$stage" == multiLibraryConnected ]]; then capture libraries-live; capture library-navigation; fi
    if [[ "$stage" == multiLibraryOffline ]]; then capture libraries-offline; capture library-secondary; fi
    if [[ "$stage" == importConnected ]]; then
      for name in import-review import-confirm import-queue sync-toolbar sync-options; do capture "$name"; done
    fi
    if [[ "$stage" == feedConnected ]]; then
      if (( current >= 923 )); then capture coverage-live; fi
      for name in feed-image feed-gif feed-video feed-landscape; do capture "$name"; done
    fi
    if [[ "$stage" == longGifOffline ]]; then
      adb exec-out run-as "$pkg" cat files/gif-cost.txt > "$out/gif-cost.txt"
      grep -Eq '^30 180 [0-9]+ [0-9]+ [0-9]+ [0-9]+$' "$out/gif-cost.txt"
      grep -Eq '^60 720 [0-9]+ [0-9]+ [0-9]+ [0-9]+$' "$out/gif-cost.txt"
    fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 934 )); then capture sample-review; fi
    if [[ "$stage" == localAiConnected ]] && (( current >= 934 )); then capture pc-ai-access; capture find-settings; fi
    if [[ "$stage" == localAiConnected ]] && (( current >= 935 )); then capture quiet-playback; fi
    if [[ "$stage" == standaloneOffline ]]; then capture standalone-gallery; if (( current >= 933 )); then capture labels-export; if (( current < 953 )); then capture labels-restore; fi; fi; if (( current >= 932 )); then capture people; fi; fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 924 )); then capture reference-match; fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 925 )); then capture capture-choices; fi
    if [[ "$stage" == feedOffline ]] && (( current >= 923 )); then capture coverage-offline; fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 921 )); then capture shortlist; fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 920 )); then capture rename-review; fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 919 && current < 953 )); then capture capture-retry; fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 917 )); then capture search-frame; fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 916 )); then capture batch-undo; fi
    if [[ "$stage" == standaloneOffline ]] && (( current >= 914 )); then capture long-window; fi
    if [[ "$stage" == videoToolsOffline ]]; then
      capture video-tools
      if (( current >= 913 )); then capture fine-timing; capture loop-options; fi
    fi
    if (( current >= 908 )); then
      if [[ "$stage" == feedConnected ]]; then capture compare-live; fi
      if [[ "$stage" == feedOffline ]]; then capture compare-offline; fi
    fi
    if [[ "$stage" == feedOffline ]]; then capture feed-offline; if (( current >= 952 )); then capture feed-options; fi; fi
    if [[ "$stage" == feedOffline ]] && (( current >= 918 )); then capture music-repair; fi
    if [[ "$stage" == feedOffline ]] && (( current >= 949 )); then capture music-linked; fi
    if [[ "$stage" == insightsConnected ]]; then
      for name in insights-live insights-history insights-storage insights-untagged; do capture "$name"; done
    fi
    if [[ "$stage" == insightsOffline ]]; then capture insights-offline; capture insights-stills; fi
    if [[ "$stage" == inspectorConnected ]]; then capture inspector-live; capture inspector-import; fi
    if [[ "$stage" == inspectorOffline ]]; then capture inspector-offline; fi
    if [[ "$stage" == importOffline ]]; then capture import-offline; capture sync-offline; fi
  done
}
for name in live live-detail landscape; do capture "$name"; done
run_extra connected
adb shell am force-stop "$pkg"
stop_server
instrument disconnectedOffline
capture eagle-labels
for name in offline offline-detail; do capture "$name"; done
adb shell am force-stop "$pkg"
instrument localTrashOffline
capture local-trash-detail
run_extra offline
node --input-type=module - "$sha" "$profile" "$previous" "$old_version" "$new_version" "$extra" <<'JS' > "$out/device.json"
const [, , sha, profile, upgradeFrom, oldVersion, newVersion, extra] = process.argv;
const checks = {pairing: true, live: true, offline: true, upgrade: true, retention: true, "local-trash": true};
for(const stage of JSON.parse(extra))checks[stage.check]=true;
console.log(JSON.stringify({sha, profile, checks, upgradeFrom, oldVersion, newVersion}, null, 2));
JS
