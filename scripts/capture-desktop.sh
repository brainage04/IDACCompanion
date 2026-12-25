#!/usr/bin/env bash
# Screenshots of the Linux desktop app, one private Xvfb display per shot, so nothing touches the live desktop.
#
#   scripts/capture-desktop.sh APP_DIR OUT_DIR GARAGE_JSON [SHOT_LIST]
#
# APP_DIR is desktopApp/build/compose/binaries/main-release/app/IDACCompanion. GARAGE_JSON is copied to a
# throwaway data directory so the Garage screens have something to show. SHOT_LIST defaults to
# scripts/desktop-shots.txt: one shot per line as `name|clicks|app args`, where clicks is `x,y x,y` window
# coordinates made after the screen has loaded. Needs xvfb-run, ffmpeg and xdotool (taken from nixpkgs on NixOS).
# LIB_PATH puts a colon list of library folders first. On NixOS the bundled libskiko gets its RUNPATH first (scripts/nixos-patch-skiko.sh) and fontconfig is pointed at
# Noto Sans CJK and DejaVu from nixpkgs.
#
# Each shot also saves the app's output as NAME.log and the window's _NET_WM_ICON property as NAME.icon.txt (scripts/netwmicon_to_png.py turns it into a PNG).
# CACHE_DIR keeps the downloaded SEGA files and images between shots, so the first shot pays the network once.
set -euo pipefail

app=${1:?APP_DIR}
out=${2:?OUT_DIR}
garage=${3:?GARAGE_JSON}
list=${4:-"$(dirname "$0")/desktop-shots.txt"}
width=${WIDTH:-1280}
height=${HEIGHT:-800}
wait_s=${WAIT_SECONDS:-14}
# Room under the window for the title bar a window manager adds.
readonly WM_EXTRA_HEIGHT=60
data=$(mktemp -d --tmpdir idac-shot-data.XXXXXX)
trap 'rm -rf -- "$data"' EXIT
cp "$garage" "$data/garage.json"
if [[ -n ${CACHE_DIR:-} ]]; then
  mkdir -p "$CACHE_DIR"
  ln -s "$CACHE_DIR" "$data/cache"
fi
mkdir -p "$out"

if [[ -n ${LIB_PATH:-} ]]; then
  export LD_LIBRARY_PATH="$LIB_PATH${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
fi
if [[ -e /etc/NIXOS ]]; then
  "$(dirname "$0")/nixos-patch-skiko.sh" "$app"
fi
if [[ -e /etc/NIXOS ]]; then
  # A bare NixOS server has no CJK font, so every Japanese string would draw as boxes.
  fonts=$(nix build --no-link --print-out-paths nixpkgs#noto-fonts-cjk-sans nixpkgs#dejavu_fonts | grep -v -- '-doc$' | sed 's|$|/share/fonts|' | sed 's|.*|<dir>&</dir>|')
  printf '<?xml version="1.0"?>\n<fontconfig>\n%s\n<cachedir>%s/fontcache</cachedir>\n</fontconfig>\n' "$fonts" "$data" >"$data/fonts.conf"
  export FONTCONFIG_FILE=$data/fonts.conf
fi
xdotool_bin=$(command -v xdotool || true)
if [[ -z $xdotool_bin ]]; then
  xdotool_bin=$(nix build --no-link --print-out-paths nixpkgs#xdotool | head -1)/bin/xdotool
fi
export XDOTOOL=$xdotool_bin
xprop_bin=$(command -v xprop || true)
if [[ -z $xprop_bin ]]; then
  xprop_bin=$(nix build --no-link --print-out-paths nixpkgs#xprop | head -1)/bin/xprop
fi
export XPROP=$xprop_bin
# A shot named wm-* runs under openbox, so the window gets a title bar that shows its icon, and AWT publishes _NET_WM_ICON.
if grep -q '^wm-' "$list"; then
  OPENBOX=$(command -v openbox || true)
  if [[ -z $OPENBOX ]]; then
    OPENBOX=$(nix build --no-link --print-out-paths nixpkgs#openbox | head -1)/bin/openbox
  fi
  export OPENBOX
fi

# shoot NAME "x,y x,y" APP_ARGS...
shoot() {
  local name=$1 clicks=$2 screen_height=$height use_wm=0
  shift 2
  if [[ $name == wm-* ]]; then
    use_wm=1
    screen_height=$((height + WM_EXTRA_HEIGHT))
  fi
  USE_WM=$use_wm CAPTURE_SIZE="${width}x${screen_height}" xvfb-run -a -s "-screen 0 ${width}x${screen_height}x24" bash -euo pipefail -c '
    app=$1; file=$2; wait_s=$3; size=$4; clicks=$5; shift 5
    if [[ $USE_WM == 1 ]]; then "$OPENBOX" >/dev/null 2>&1 & sleep 2; fi
    "$app/bin/IDACCompanion" --window "$size" "$@" >"${file%.png}.log" 2>&1 &
    pid=$!
    cleanup() {
      status=$?
      kill "$pid" 2>/dev/null || true
      wait "$pid" 2>/dev/null || true
      exit "$status"
    }
    trap cleanup EXIT
    sleep "$wait_s"
    kill -0 "$pid" 2>/dev/null || { echo "IDACCompanion is not running after ${wait_s}s" >&2; exit 1; }
    for click in $clicks; do
      "$XDOTOOL" mousemove "${click%,*}" "${click#*,}" click 1
      sleep 2
    done
    kill -0 "$pid" 2>/dev/null || { echo "IDACCompanion exited before capture" >&2; exit 1; }
    # AWT names several windows alike; only the top-level one carries the icon.
    for wid in $("$XDOTOOL" search --sync --name "IDAC Companion"); do
      "$XPROP" -id "$wid" -notype 32c _NET_WM_ICON >"${file%.png}.icon.txt"
      grep -q = "${file%.png}.icon.txt" && break
    done
    ffmpeg -loglevel error -y -f x11grab -video_size "$CAPTURE_SIZE" -i "$DISPLAY" -frames:v 1 "$file"
  ' _ "$app" "$out/$name.png" "$wait_s" "${width}x${height}" "$clicks" --data-dir "$data" "$@"
}

while IFS='|' read -r name clicks args; do
  [[ -z $name || $name == \#* ]] && continue
  # shellcheck disable=SC2086 # the app arguments in the list file are split on spaces on purpose
  shoot "$name" "$clicks" $args
done <"$list"
