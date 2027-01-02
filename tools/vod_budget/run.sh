#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
lab="$PWD/tools/vod_budget"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
(cd "$work"; bash "$lab/generate.sh")
bash "$lab/host.sh" "$work"
python3 -B "$lab/verify.py" "$work"
