#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${ROOT}/android/app/build/outputs/apk/debug/app-debug.apk"
[[ -f "$APK" ]] || APK="${ROOT}/android/app/build/outputs/apk/release/app-release-unsigned.apk"

if ! command -v adb >/dev/null 2>&1; then
  echo "[ERROR] adb not found. Install Android Platform-Tools first." >&2
  exit 1
fi

echo "Checking connected Android device..."
adb devices
echo ""
echo "[Phase 0] Hardware capability probe:"
adb shell getprop ro.product.manufacturer || true
adb shell getprop ro.product.model || true
adb shell getprop ro.build.version.release || true
adb shell getprop ro.build.version.sdk || true
adb shell dumpsys bluetooth_manager | grep -iE 'ActiveDevice|A2dpStateMachine|MaxConnected|LeAudio|Broadcast' || true
echo ""

if [[ ! -f "$APK" ]]; then
  echo "Building APK from source..."
  (cd "${ROOT}/android" && ./gradlew assembleDebug)
  APK="${ROOT}/android/app/build/outputs/apk/debug/app-debug.apk"
fi

echo "Installing ${APK}..."
adb install -r "$APK"
echo "[OK] Installed PK AUDIO ROUTER!"
adb shell monkey -p com.pkpranav.pkaudiorouter -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
echo "Reminder: For Tier 2 combined routing without root, install Shizuku (https://github.com/RikkaApps/Shizuku)."
