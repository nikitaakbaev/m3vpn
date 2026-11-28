#!/usr/bin/env bash
# Structural smoke test for release artifacts. Works without installing them.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST="${1:-$ROOT/dist}"
fail=0
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

required=(
  usr/bin/m3vpn
  usr/lib/m3vpn/m3vpn-helper
  usr/lib/m3vpn/sidecars/bin/xray
  usr/lib/m3vpn/sidecars/bin/hiddify-sing-box
  usr/lib/systemd/system/m3vpn-helper.service
  usr/share/applications/cc.m3vpn.desktop
  usr/share/licenses/m3vpn/LICENSE
  usr/share/licenses/m3vpn/LICENSE.xray
  usr/share/licenses/m3vpn/LICENSE.sing-box
  usr/share/licenses/m3vpn/LICENSE.geo
)

check_listing() {
  local label="$1" listing="$2"
  local entry
  for entry in "${required[@]}"; do
    if ! grep -qx "$entry" "$listing"; then
      echo "MISSING  $label: $entry"
      fail=1
    fi
  done
  if grep -qE '(^|/)\.secrets(/|$)|(^|/)\.git(/|$)' "$listing"; then
    echo "LEAK     $label contains private paths"
    fail=1
  fi
  echo "OK       $label structure"
}

check_archive() {
  local archive="$1" label="$2"
  bsdtar -tf "$archive" 2>/dev/null | sed 's|^\./||' > "$work/listing" || {
    echo "BROKEN   $label"
    fail=1
    return
  }
  check_listing "$label" "$work/listing"
}

check_deb() {
  local archive="$1"
  local data
  data="$(ar t "$archive" | grep '^data.tar' | head -1)"
  [ -n "$data" ] || {
    echo "BROKEN   $(basename "$archive"): no data.tar"
    fail=1
    return
  }
  ar p "$archive" "$data" | tar -tzf - | sed 's|^\./||' > "$work/listing"
  check_listing "$(basename "$archive")" "$work/listing"
}

check_rpm() {
  local archive="$1"
  if command -v rpm >/dev/null 2>&1; then
    rpm -qlp "$archive" | sed 's|^/||' > "$work/listing"
    check_listing "$(basename "$archive")" "$work/listing"
  else
    echo "SKIP     $(basename "$archive"): rpm is not installed"
  fi
}

check_appimage() {
  local archive="$1"
  chmod +x "$archive"
  local absolute
  absolute="$(readlink -f "$archive")"
  local extract="$work/appimage"
  mkdir -p "$extract"
  ( trap - EXIT; cd "$extract" && "$absolute" --appimage-extract ) >/dev/null 2>&1
  local appdir="$extract/squashfs-root"
  if [ ! -d "$appdir" ]; then
    echo "BROKEN   $(basename "$archive"): appimage extract failed"
    fail=1
    return
  fi
  if [ ! -x "$appdir/AppRun" ] || [ ! -x "$appdir/usr/bin/m3vpn" ]; then
    echo "BROKEN   $(basename "$archive"): AppRun or app binary missing"
    fail=1
  fi
  local appimage_required=(
    usr/lib/m3vpn/sidecars/bin/xray
    usr/lib/m3vpn/sidecars/bin/hiddify-sing-box
    usr/share/applications/cc.m3vpn.desktop
    usr/share/licenses/m3vpn/LICENSE
    usr/share/licenses/m3vpn/LICENSE.xray
    usr/share/licenses/m3vpn/LICENSE.sing-box
    usr/share/licenses/m3vpn/LICENSE.geo
    usr/share/doc/m3vpn/THIRD-PARTY.md
  )
  local entry
  for entry in "${appimage_required[@]}"; do
    [ -e "$appdir/$entry" ] || {
      echo "MISSING  $(basename "$archive"): $entry"
      fail=1
    }
  done
  echo "OK       $(basename "$archive") structure"
  rm -rf "$appdir"
}

shopt -s nullglob
artifacts=("$DIST"/*.pkg.tar.zst "$DIST"/*.tar.gz "$DIST"/*.deb "$DIST"/*.rpm "$DIST"/*.AppImage)
[ "${#artifacts[@]}" -gt 0 ] || {
  echo "no artifacts in $DIST" >&2
  exit 1
}

for artifact in "${artifacts[@]}"; do
  case "$artifact" in
    *.pkg.tar.zst|*.tar.gz) check_archive "$artifact" "$(basename "$artifact")" ;;
    *.deb) check_deb "$artifact" ;;
    *.rpm) check_rpm "$artifact" ;;
    *.AppImage) check_appimage "$artifact" ;;
  esac
done

if [ "$fail" -ne 0 ]; then
  echo "package smoke test failed"
  exit 1
fi
echo "all package artifacts look complete"
