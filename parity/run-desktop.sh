#!/usr/bin/env bash
# Usage: parity/run-desktop.sh PLATFORM OUT_DIR [scene,scene]
# Renders every parity scene with this machine's JVM and Skia and writes OUT_DIR/PLATFORM/<scene>.png and .json.
set -euo pipefail
cd "$(dirname "$0")/.."
platform=${1:?platform name (linux, windows, macos)}
out=$(realpath -m "${2:?output directory}")
args=(-Pparity.out="$out" -Pparity.platform="$platform")
[[ -n ${3:-} ]] && args+=(-Pparity.scenes="$3")
./gradlew --console=plain :shared:parityDesktop "${args[@]}"
