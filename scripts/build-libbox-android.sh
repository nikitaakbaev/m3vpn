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
# Build one ABI at a time. The full build_libbox tag set pulls in Tailscale,
# USB/IP and OpenVPN, which makes the Android c-shared link very heavy; the
# mobile client only needs the proxy protocols.
LIBBOX_TARGET="${LIBBOX_TARGET:-android/arm64}"
TAGS="with_gvisor,with_quic,with_dhcp,with_wireguard,with_utls,with_clash_api,with_awg,badlinkname,tfogo_checklinkname0"
GOMOBILE="$(go env GOPATH)/bin/gomobile"
HOST_TAG="$(go env GOHOSTOS)-x86_64"
export ANDROID_HOME="${ANDROID_HOME:?ANDROID_HOME is required}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
export NDK="$ANDROID_NDK_HOME"
export PATH="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG/bin:$PATH"

(
  cd "$SRC"
  "$GOMOBILE" bind \
    -v \
    -o libbox.aar \
    -target "$LIBBOX_TARGET" \
    -androidapi 24 \
    -javapkg=io.nekohasekai \
    -libname=box \
    -ldflags "-X github.com/sagernet/sing-box/constant.Version=1.0.0 -checklinkname=0 -s -w -buildid=" \
    -trimpath \
    -buildvcs=false \
    -tags "$TAGS" \
    ./experimental/libbox
)

[ -f "$SRC/libbox.aar" ] || {
  echo "libbox.aar was not produced" >&2
  exit 1
}
mkdir -p "$ROOT/apps/android/app/libs"
cp "$SRC/libbox.aar" "$ROOT/apps/android/app/libs/libbox.aar"
echo "==> $ROOT/apps/android/app/libs/libbox.aar"
ls -lh "$ROOT/apps/android/app/libs/libbox.aar"
