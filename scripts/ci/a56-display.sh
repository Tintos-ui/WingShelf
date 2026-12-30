#!/usr/bin/env bash
# Customize the disposable phone AVD before boot so screenshots reflect the
# native panel size, without stretching or letterboxing a wm size override.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
config="${ANDROID_AVD_HOME:?}/WingShelf_A56.avd/config.ini"
test -f "$config"
sed -Ei '/^[[:space:]]*(hw\.lcd\.(width|height|density)|skin\.(name|path))[[:space:]]*=/d' "$config"
cat >> "$config" <<'DISPLAY'

hw.lcd.width=1080
hw.lcd.height=2340
hw.lcd.density=420
skin.name=1080x2340
skin.path=1080x2340
DISPLAY
