#!/usr/bin/env bash
# Usage: PARITY_AVD=NAME parity/run-android.sh OUT_DIR [scene,scene]
# Boots the AVD named in PARITY_AVD on its own emulator port, runs the instrumented parity test on that serial only,
# and pulls OUT_DIR/android/<scene>.png and .json. Never touches a phone.
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(realpath -m "${1:?output directory}")
scenes=${2:-}
port=${PARITY_EMULATOR_PORT:-5584}
serial=emulator-$port
sdk=${ANDROID_SDK_ROOT:?ANDROID_SDK_ROOT must point at the Android SDK}
avd=${PARITY_AVD:?PARITY_AVD must name an Android AVD}
app=com.brainage04.idaccompanion.debug
test_package=$app.test

./gradlew --console=plain :androidApp:assembleDebug :androidApp:assembleDebugAndroidTest

"$sdk/emulator/emulator" -avd "$avd" -read-only -port "$port" -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect > "$out.emulator.log" 2>&1 &
emulator_pid=$!
trap 'adb -s "$serial" emu kill >/dev/null 2>&1 || kill "$emulator_pid" 2>/dev/null; wait "$emulator_pid" 2>/dev/null || true' EXIT

adb -s "$serial" wait-for-device
until [[ $(adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; do sleep 2; done
adb -s "$serial" shell settings put global window_animation_scale 0
adb -s "$serial" shell settings put global transition_animation_scale 0
adb -s "$serial" shell settings put global animator_duration_scale 0

adb -s "$serial" install -r -t androidApp/build/outputs/apk/debug/androidApp-debug.apk
adb -s "$serial" install -r -t androidApp/build/outputs/apk/androidTest/debug/androidApp-debug-androidTest.apk
extra=()
[[ -n $scenes ]] && extra=(-e scenes "$scenes")
adb -s "$serial" shell am instrument -w -e class com.brainage04.idaccompanion.parity.ParityTest "${extra[@]}" "$test_package/androidx.test.runner.AndroidJUnitRunner" | tee "$out.instrument.log"
grep -q '^OK ' "$out.instrument.log"

mkdir -p "$out"
adb -s "$serial" pull "/sdcard/Android/data/$app/files/parity/android" "$out/"
