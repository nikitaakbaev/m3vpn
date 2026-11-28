#!/usr/bin/env bash
# Push packaging/aur to the AUR. Requires an AUR SSH key and a clean git identity.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="${1:-$(python3 -c 'import json; print(json.load(open("apps/desktop/src-tauri/tauri.conf.json"))["version"])')}"
SUMS="${2:-$ROOT/dist/SHA256SUMS}"

command -v makepkg >/dev/null 2>&1 || {
  echo "makepkg is required (install base-devel)" >&2
  exit 1
}
[[ -f "$SUMS" ]] || {
  echo "missing $SUMS; publish the GitHub release first" >&2
  exit 1
}

bash "$ROOT/scripts/update-aur.sh" "$VERSION" "$SUMS"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
git clone "ssh://aur@aur.archlinux.org/m3vpn-bin.git" "$work/m3vpn-bin"
cp "$ROOT/packaging/aur/PKGBUILD" "$ROOT/packaging/aur/m3vpn-bin.install" "$work/m3vpn-bin/"
(
  cd "$work/m3vpn-bin"
  makepkg --printsrcinfo > .SRCINFO
  git add PKGBUILD m3vpn-bin.install .SRCINFO
  git -c user.name="m3vpn" -c user.email="m3vpn@localhost" commit -m "m3vpn-bin $VERSION"
  git push origin master
)

echo "published m3vpn-bin $VERSION to AUR"
