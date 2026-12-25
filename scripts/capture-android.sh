#!/usr/bin/env bash
# Screenshots of the Android app on one explicitly named device.
#
#   scripts/capture-android.sh SERIAL APK OUT_DIR [GARAGE_JSON]
#
# The APK is installed with `adb install -r`. The debug build's application id ends in `.debug`, so it never
# replaces a release install; set PACKAGE=com.brainage04.idaccompanion.debug for it. With GARAGE_JSON the garage
# file is written through run-as, which only works on the debug build. Unlock the
# screen before running.
set -euo pipefail

serial=${1:?SERIAL}
apk=${2:?APK}
out=${3:?OUT_DIR}
garage=${4:-}
wait_s=${WAIT_SECONDS:-6}
adb=("${ADB:-adb}" -s "$serial")
mkdir -p "$out"

package=${PACKAGE:-com.brainage04.idaccompanion}
"${adb[@]}" install -r "$apk" >/dev/null
if [[ -n $garage ]]; then
  "${adb[@]}" shell am force-stop "$package"
  state=""
  if ! state=$("${adb[@]}" shell "run-as $package sh -c 'mkdir -p files || exit 2; if [ -e files/garage.json.capture-backup ]; then echo backup-exists; elif [ -f files/garage.json ]; then mv files/garage.json files/garage.json.capture-backup || exit 3; echo had-garage; else echo no-garage; fi'" | tr -d '\r'); then
    echo "could not inspect the existing garage on the device" >&2
    exit 1
  fi
  case $state in
    had-garage) had_garage=1 ;;
    no-garage) had_garage=0 ;;
    backup-exists)
      echo "refusing to capture: files/garage.json.capture-backup already exists on the device from an earlier run; restore or remove it first" >&2
      exit 1
      ;;
    *)
      echo "could not inspect or preserve the existing garage on the device: got '$state'" >&2
      exit 1
      ;;
  esac
  restore_garage() {
    local status=$?
    "${adb[@]}" shell am force-stop "$package" >/dev/null 2>&1 || true
    local outcome=""
    if [[ $had_garage == 1 ]]; then
      if ! outcome=$("${adb[@]}" shell "run-as $package sh -c 'if [ -f files/garage.json.capture-backup ]; then mv files/garage.json.capture-backup files/garage.json && echo restored; else echo missing; fi'" | tr -d '\r') || [[ $outcome != restored ]]; then
        echo "failed to restore garage.json (device said '$outcome'); the original is at files/garage.json.capture-backup" >&2
        [[ $status == 0 ]] && status=1
        exit "$status"
      fi
    else
      if ! outcome=$("${adb[@]}" shell "run-as $package sh -c 'rm -f files/garage.json && echo removed'" | tr -d '\r') || [[ $outcome != removed ]]; then
        echo "failed to remove the capture garage.json from the device (device said '$outcome')" >&2
        [[ $status == 0 ]] && status=1
        exit "$status"
      fi
    fi
    exit "$status"
  }
  trap restore_garage EXIT
  written=""
  if ! written=$("${adb[@]}" shell "run-as $package sh -c 'cat > files/garage.json && echo written'" < "$garage" | tr -d '\r') || [[ $written != written ]]; then
    echo "failed to write the capture garage.json on the device (device said '$written')" >&2
    exit 1
  fi
fi

# shot NAME "x,y x,y" INTENT_EXTRAS...   Taps are screen pixels, made after the screen has loaded.
shot() {
  local name=$1 taps=$2
  shift 2
  "${adb[@]}" shell am force-stop "$package"
  "${adb[@]}" shell am start -W -n "$package/com.brainage04.idaccompanion.MainActivity" "$@" >/dev/null
  sleep "$wait_s"
  for tap in $taps; do
    "${adb[@]}" shell input tap "${tap%,*}" "${tap#*,}"
    sleep 2
  done
  "${adb[@]}" exec-out screencap -p > "$out/$name.png"
}

shot android-rankings-dark "" --ez idac.dark true --es idac.tab Rankings
shot android-rankings-filters-dark "540,355" --ez idac.dark true --es idac.tab Rankings
shot android-rankings-car-class-dark "" --ez idac.dark true --es idac.tab Rankings --ei idac.car 0 --es idac.class DH
shot android-events-dark "" --ez idac.dark true --es idac.tab Rankings --ez idac.events true
shot android-catalog-search-dark "" --ez idac.dark true --es idac.tab Catalog --es idac.query takumi
shot android-catalog-car-dark "" --ez idac.dark true --es idac.tab Catalog --es idac.select car:0
shot android-catalog-course-light "" --ez idac.dark false --es idac.tab Catalog --es idac.select course:100
shot android-garage-times-dark "" --ez idac.dark true --es idac.tab Garage
shot android-garage-add-time-dark "858,696" --ez idac.dark true --es idac.tab Garage
shot android-garage-cars-dark "539,537" --ez idac.dark true --es idac.tab Garage
shot android-garage-unlocks-dark "870,537" --ez idac.dark true --es idac.tab Garage
