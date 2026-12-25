#!/usr/bin/env bash
# Gives the bundled libskiko a RUNPATH on NixOS, so the packaged desktop app starts without LD_LIBRARY_PATH.
#
#   scripts/nixos-patch-skiko.sh APP_DIR      APP_DIR is .../app/IDACCompanion (holds lib/app/libskiko-linux-x64.so)
#
# libskiko-linux-x64.so needs libGL, libX11, libfontconfig and libstdc++, which NixOS keeps only in the store.
# Compose Desktop already points -Dskiko.library.path at lib/app, so patching that file is enough.
# Does nothing off NixOS. Runs again safely: the RUNPATH is replaced, not appended to.
set -euo pipefail

app=${1:?APP_DIR}
lib="$app/lib/app/libskiko-linux-x64.so"

if [[ ! -e /etc/NIXOS ]]; then
  echo "nixos-patch-skiko: not NixOS, nothing to patch"
  exit 0
fi
[[ -f $lib ]] || { echo "nixos-patch-skiko: $lib does not exist" >&2; exit 1; }
command -v nix >/dev/null || { echo "nixos-patch-skiko: nix is not on PATH" >&2; exit 1; }

# One output path per line; the first line of each package is its default output.
store_paths=$(nix build --no-link --print-out-paths \
  nixpkgs#libglvnd nixpkgs#libx11 nixpkgs#fontconfig.lib nixpkgs#stdenv.cc.cc.lib nixpkgs#patchelf)

rpath=/run/opengl-driver/lib
patchelf=
while IFS= read -r path; do
  if [[ -x $path/bin/patchelf ]]; then
    patchelf=$path/bin/patchelf
  elif [[ -d $path/lib ]]; then
    rpath="$path/lib:$rpath"
  fi
done <<<"$store_paths"
[[ -n $patchelf ]] || { echo "nixos-patch-skiko: nixpkgs#patchelf did not build" >&2; exit 1; }

"$patchelf" --set-rpath "$rpath" "$lib"
echo "nixos-patch-skiko: $lib RUNPATH=$("$patchelf" --print-rpath "$lib")"
