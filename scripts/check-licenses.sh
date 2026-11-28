#!/usr/bin/env bash
# Verify that every bundled sidecar has a vendored license and a package entry.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DOC="$ROOT/packaging/linux/THIRD-PARTY.md"
LICENSES="$ROOT/packaging/linux/licenses"
fail=0

check_license() {
  local file="$1" component="$2"
  if [ ! -s "$LICENSES/$file" ]; then
    echo "MISSING  $LICENSES/$file ($component)"
    fail=1
    return
  fi
  if ! grep -q "$component" "$DOC"; then
    echo "MISSING  $component in THIRD-PARTY.md"
    fail=1
    return
  fi
  echo "OK       $component ($file)"
}

check_license LICENSE.xray "Xray-core"
check_license LICENSE.sing-box "hiddify-sing-box"
check_license LICENSE.geo "GeoIP"

if ! grep -q "LICENSE.xray" "$ROOT/scripts/package-arch.sh"; then
  echo "MISSING  LICENSE.xray is not staged by package-arch.sh"
  fail=1
fi
if ! grep -q "LICENSE.geo" "$ROOT/scripts/package-arch.sh"; then
  echo "MISSING  LICENSE.geo is not staged by package-arch.sh"
  fail=1
fi
if ! grep -q "LICENSE.sing-box" "$ROOT/scripts/package-arch.sh"; then
  echo "MISSING  LICENSE.sing-box is not staged by package-arch.sh"
  fail=1
fi

if [ "$fail" -ne 0 ]; then
  echo "sidecar license check failed"
  exit 1
fi

echo "all sidecar licenses are present"
