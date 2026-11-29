#!/usr/bin/env bash
# Emulator smoke test: install the debug APK, launch it, and fail on a native
# load error. Run from the repository root after the APK was downloaded to apk/.
set -euo pipefail

APK="${APK:-apk/app-debug.apk}"
[ -f "$APK" ] || { echo "missing $APK" >&2; exit 1; }

adb install -r "$APK"
adb shell am start -n dev.m3vpn/.MainActivity
sleep 10
adb logcat -d > logcat.txt

if ! grep -q "libbox go" logcat.txt; then
  echo "libbox did not load" >&2
  grep -iE "libbox|UnsatisfiedLinkError|FATAL" logcat.txt | tail -30 >&2 || true
  exit 1
fi
if ! grep -q "config-check ok" logcat.txt; then
  echo "config-check did not pass" >&2
  grep -iE "config-check" logcat.txt | tail -20 >&2 || true
  exit 1
fi
if grep -q "config-check failed" logcat.txt; then
  echo "sing-box rejected a generated config" >&2
  grep -A 20 "config-check failed" logcat.txt >&2 || true
  exit 1
fi
if grep -qE "FATAL EXCEPTION|UnsatisfiedLinkError" logcat.txt; then
  echo "native or app crash detected" >&2
  grep -A 25 -E "FATAL EXCEPTION|UnsatisfiedLinkError" logcat.txt >&2 || true
  exit 1
fi
echo "emulator smoke passed"
