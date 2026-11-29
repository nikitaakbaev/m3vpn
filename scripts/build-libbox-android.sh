#!/usr/bin/env bash
# Build the sing-box libbox AAR for Android from the pinned hiddify fork.
#
# This is the remaining integration step for P6 TUN mode. It needs:
#   - ANDROID_HOME / ANDROID_NDK_HOME
#   - JAVA_HOME pointing at openjdk 17 (libbox checks the version text)
#   - the hiddify-sing-box source produced by scripts/build-sidecars.sh
#
# The AAR is copied to apps/android/app/libs/libbox.aar, where the Gradle
# build picks it up automatically when present.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="$ROOT/.tools/hiddify-sing-box"

[ -d "$SRC/.git" ] || {
  echo "missing $SRC; run scripts/build-sidecars.sh first" >&2
  exit 1
}
[ -n "${ANDROID_HOME:-}" ] || { echo "ANDROID_HOME is not set" >&2; exit 1; }
[ -n "${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}" ] || {
  echo "ANDROID_NDK_HOME/ANDROID_NDK_ROOT is not set" >&2
  exit 1
}

export PATH="$ROOT/.tools/go/bin:$PATH"
export GOTOOLCHAIN=local

echo "==> gomobile"
go install github.com/sagernet/gomobile/cmd/gomobile@v0.1.13
go install github.com/sagernet/gomobile/cmd/gobind@v0.1.13
export PATH="$(go env GOPATH)/bin:$PATH"

echo "==> libbox"
# Build one ABI at a time: the pinned fork's 32-bit build fails the c-shared
# link, and a single ABI keeps the runner within memory/disk limits.
LIBBOX_TARGET="${LIBBOX_TARGET:-android/arm64}"
(
  cd "$SRC"
  go run ./cmd/internal/build_libbox -target android -platform "$LIBBOX_TARGET"
)

[ -f "$SRC/libbox.aar" ] || {
  echo "libbox.aar was not produced" >&2
  exit 1
}
mkdir -p "$ROOT/apps/android/app/libs"
cp "$SRC/libbox.aar" "$ROOT/apps/android/app/libs/libbox.aar"
echo "==> $ROOT/apps/android/app/libs/libbox.aar"
ls -lh "$ROOT/apps/android/app/libs/libbox.aar"
