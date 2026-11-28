#!/usr/bin/env bash
# Cross-compile the Rust mobile core for Android and assemble a debug APK.
# Requires: cargo-ndk, Rust Android targets, an Android NDK, and a Gradle 8.11
# distribution on PATH (or a committed wrapper).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

ABIS="${ABIS:-arm64-v8a x86_64}"
JNI_DIR="$ROOT/apps/android/app/src/main/jniLibs"

command -v cargo >/dev/null 2>&1 || { echo "cargo is required" >&2; exit 1; }
command -v cargo-ndk >/dev/null 2>&1 || { echo "cargo-ndk is required" >&2; exit 1; }

echo "==> Rust mobile core for Android"
mkdir -p "$JNI_DIR"
(
  cd "$ROOT/crates/mobile"
  cargo ndk -o "$JNI_DIR" $(for abi in $ABIS; do printf '%s ' "-t $abi"; done) \
    build --release
)

find "$JNI_DIR" -name 'libm3vpn_mobile.so' -exec ls -lh {} \;

echo "==> Android APK"
if command -v gradle >/dev/null 2>&1; then
  GRADLE=gradle
elif [ -x "$ROOT/apps/android/gradlew" ]; then
  GRADLE="$ROOT/apps/android/gradlew"
else
  echo "gradle is required (put a Gradle 8.11 distribution on PATH)" >&2
  exit 1
fi

(
  cd "$ROOT/apps/android"
  "$GRADLE" --no-daemon assembleDebug
)

apk="$ROOT/apps/android/app/build/outputs/apk/debug/app-debug.apk"
[ -f "$apk" ] || { echo "APK missing: $apk" >&2; exit 1; }
echo "==> APK: $apk"
ls -lh "$apk"
