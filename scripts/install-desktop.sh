#!/usr/bin/env bash
# Installs the built Linux desktop app for the current user so it shows in the KDE launcher with its icon.
#
#   scripts/install-desktop.sh [APP_DIR]     APP_DIR defaults to the :desktopApp:createReleaseDistributable output
#   scripts/install-desktop.sh --entry-only APP_DIR     only the icons and the launcher entry, for a Linux without Nix
#   scripts/install-desktop.sh --uninstall
#
# Everything lands under $XDG_DATA_HOME (default ~/.local/share): the app in idac-companion/app, a launcher in ~/.local/bin/idac-companion,
# idac-companion.desktop and the icon sizes in desktopApp/packaging/icons. A plain copy keeps the file times, which the AOT cache
# checks when it loads, so the cache still applies (a Nix store copy resets them and would not).
# On NixOS the app needs libGL, libX11, libfontconfig and libstdc++, which Skiko loads at start. The launcher puts
# them first on LD_LIBRARY_PATH from nixpkgs, plus /run/opengl-driver/lib for the GPU driver.
# Every /nix/store path the app or the launcher uses gets a GC root under idac-companion/gcroots, so nix-collect-garbage keeps them.
set -euo pipefail

name=IDACCompanion
title='IDAC Companion'
id=idac-companion
# Attributes of the nixpkgs whose lib folders the launcher needs.
lib_attrs=(libglvnd libx11 fontconfig.lib stdenv.cc.cc.lib)

repo=$(cd "$(dirname "$0")/.." && pwd)
data=${XDG_DATA_HOME:-$HOME/.local/share}
dest=$data/$id
launcher=$HOME/.local/bin/$id
entry=$data/applications/$id.desktop
icons=$data/icons/hicolor

old_icon=$icons/scalable/apps/$id.svg

install_entry() { # EXECUTABLE
  rm -f -- "$old_icon"
  mkdir -p "$(dirname "$entry")"
  for dir in "$repo"/desktopApp/packaging/icons/hicolor/*/; do
    install -Dm644 "$dir/apps/$id.png" "$icons/$(basename "$dir")/apps/$id.png"
  done
  sed "s|@EXEC@|$1|" "$repo/desktopApp/packaging/$id.desktop" >"$entry"
  if command -v update-desktop-database >/dev/null; then update-desktop-database "$data/applications"; fi
  if command -v gtk-update-icon-cache >/dev/null; then gtk-update-icon-cache -q -t "$icons"; fi
}

if [[ ${1:-} == --uninstall ]]; then
  # The Garage and the settings live in $dest too.
  rm -rf -- "$dest/app" "$dest/gcroots" "$launcher" "$entry" "$icons"/*/apps/"$id.png" "$old_icon"
  echo "Removed $title"
  exit 0
fi

if [[ ${1:-} == --entry-only ]]; then
  app=$(realpath "${2:?APP_DIR}")
  [[ -x $app/bin/$name ]] || { echo "install-desktop: $app/bin/$name is not an executable" >&2; exit 1; }
  install_entry "$app/bin/$name"
  echo "Installed $title: $entry"
  exit 0
fi

app=${1:-$repo/desktopApp/build/compose/binaries/main-release/app/$name}
[[ -x $app/bin/$name ]] || { echo "install-desktop: $app/bin/$name is not built. Run :desktopApp:createReleaseDistributable first." >&2; exit 1; }

mkdir -p "$dest/gcroots/libs" "$dest/gcroots/refs" "$(dirname "$launcher")"
rsync -a --delete "$app/" "$dest/app/"

# GC roots: one per library attribute, and one per store path found inside the app (the jlink runtime's rpaths and the AOT cache).
rm -f "$dest"/gcroots/libs/* "$dest"/gcroots/refs/*
lib_path=
for attr in "${lib_attrs[@]}"; do
  attr_path=$(nix eval --raw "nixpkgs#$attr.outPath")
  nix-store --add-root "$dest/gcroots/libs/$attr" --indirect --realise "$attr_path" >/dev/null
  lib_path+=$attr_path/lib:
done
while read -r store_path; do
  [[ -e $store_path ]] || { echo "install-desktop: the app needs $store_path, which this host does not have" >&2; exit 1; }
  nix-store --add-root "$dest/gcroots/refs/$(basename "$store_path")" --indirect --realise "$store_path" >/dev/null
done < <(grep -rhaoE '/nix/store/[0-9a-z]{32}-[A-Za-z0-9+._-]+' "$dest/app" | sort -u)

cat >"$launcher" <<EOF
#!/usr/bin/env bash
export LD_LIBRARY_PATH="${lib_path}/run/opengl-driver/lib\${LD_LIBRARY_PATH:+:\$LD_LIBRARY_PATH}"
exec "$dest/app/bin/$name" "\$@"
EOF
chmod +x "$launcher"

install_entry "$launcher"
echo "Installed $title: $entry"
