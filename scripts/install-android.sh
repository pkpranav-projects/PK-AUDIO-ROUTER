#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_PKG="com.pkpranav.pkaudiorouter"
SHIZUKU_PKG="moe.shizuku.privileged.api"
SHIZUKU_START="/sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
DRY_RUN=0
SHIZUKU_MODE="ask"

for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    --with-shizuku) SHIZUKU_MODE="yes" ;;
    --normal) SHIZUKU_MODE="no" ;;
    -h|--help)
      echo "Usage: $0 [--dry-run] [--with-shizuku | --normal]"
      exit 0
      ;;
    *)
      echo "[ERROR] Unknown option: $arg" >&2
      exit 1
      ;;
  esac
done

APK="${ROOT}/android/app/build/outputs/apk/debug/app-debug.apk"
[[ -f "$APK" ]] || APK="${ROOT}/android/app/build/outputs/apk/release/app-release-unsigned.apk"

ADB="$(command -v adb || true)"
if [[ -z "$ADB" ]]; then
  for candidate in \
    "${ANDROID_HOME:-}/platform-tools/adb" \
    "${ANDROID_SDK_ROOT:-}/platform-tools/adb" \
    "${HOME}/Android/Sdk/platform-tools/adb"; do
    if [[ -n "$candidate" && -x "$candidate" ]]; then
      ADB="$candidate"
      break
    fi
  done
fi

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "[DRY-RUN] ADB: ${ADB:-not found}"
  echo "[DRY-RUN] APK: ${APK}"
  echo "[DRY-RUN] Shizuku mode: ${SHIZUKU_MODE}"
  echo "[DRY-RUN] Steps:"
  echo "  1. Check authorized Android device (adb get-state)"
  echo "  2. Probe Bluetooth A2DP / LE Audio capabilities"
  echo "  3. Build APK if missing (android/gradlew assembleDebug)"
  echo "  4. Install APK and pre-grant runtime permissions (adb install -r -g)"
  echo "  5. Ensure BLUETOOTH_CONNECT and POST_NOTIFICATIONS are granted"
  echo "  6. Optionally install official Shizuku APK (RikkaApps/Shizuku) and start via start.sh"
  echo "  7. Launch PK AUDIO ROUTER"
  exit 0
fi

if [[ -z "$ADB" ]]; then
  echo "[ERROR] adb not found. Install Android Platform-Tools first." >&2
  exit 1
fi

echo "=============================================="
echo "  PK AUDIO ROUTER - Android One-Click Setup"
echo "=============================================="
echo ""
echo "[1/5] Checking connected Android device..."
"$ADB" devices
STATE="$("$ADB" get-state 2>/dev/null || true)"
if [[ "$STATE" != "device" ]]; then
  echo ""
  echo "[ERROR] No authorized Android device detected." >&2
  echo "Enable Developer Options > USB Debugging on your phone, connect via USB, and tap Allow." >&2
  exit 1
fi

echo ""
echo "[2/5] Hardware capability probe (A2DP / LE Audio):"
"$ADB" shell getprop ro.product.manufacturer || true
"$ADB" shell getprop ro.product.model || true
"$ADB" shell getprop ro.build.version.release || true
"$ADB" shell getprop ro.build.version.sdk || true
"$ADB" shell dumpsys bluetooth_manager | grep -iE 'ActiveDevice|A2dpStateMachine|MaxConnected|LeAudio|Broadcast' || true
echo ""

if [[ ! -f "$APK" ]]; then
  echo "[INFO] No local APK found. Building from source..."
  (cd "${ROOT}/android" && ./gradlew assembleDebug)
  APK="${ROOT}/android/app/build/outputs/apk/debug/app-debug.apk"
fi

echo "[3/5] Installing PK AUDIO ROUTER and pre-granting permissions..."
"$ADB" install -r -g "$APK"
"$ADB" shell pm grant "$APP_PKG" android.permission.BLUETOOTH_CONNECT >/dev/null 2>&1 || true
"$ADB" shell pm grant "$APP_PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
echo "[OK] Installed and granted Bluetooth + notification permissions automatically."
echo ""

echo "[4/5] Shizuku setup (only needed for Shizuku Way if Normal Way plays 1 earphone):"
if [[ "$SHIZUKU_MODE" == "ask" ]]; then
  read -r -p "Install/start Shizuku now so both modes are ready? [Y/n]: " ANS || ANS="Y"
  if [[ "${ANS,,}" == "n" ]]; then
    SHIZUKU_MODE="no"
  else
    SHIZUKU_MODE="yes"
  fi
fi

install_and_start_shizuku() {
  if ! "$ADB" shell pm path "$SHIZUKU_PKG" 2>/dev/null | grep -q '^package:'; then
    echo "Downloading official latest Shizuku APK from github.com/RikkaApps/Shizuku..."
    local tmp_apk=""
    tmp_apk="$(mktemp /tmp/pk-shizuku-XXXXXX.apk)"
    local apk_url=""
    apk_url="$(curl -fsSL -H 'User-Agent: PKAudioRouter-Installer' \
      https://api.github.com/repos/RikkaApps/Shizuku/releases/latest \
      | grep -oE 'https://[^"]+\.apk' | head -n 1 || true)"
    if [[ -z "$apk_url" ]]; then
      rm -f "$tmp_apk"
      echo "[WARN] Could not resolve Shizuku APK URL. Install manually from https://github.com/RikkaApps/Shizuku/releases/latest"
      return 0
    fi
    if curl -fsSL -L -o "$tmp_apk" "$apk_url"; then
      echo "Installing Shizuku..."
      if "$ADB" install -r "$tmp_apk"; then
        echo "[OK] Shizuku installed."
      else
        echo "[WARN] Shizuku install failed. Install manually from https://github.com/RikkaApps/Shizuku/releases/latest"
        rm -f "$tmp_apk"
        return 0
      fi
    else
      echo "[WARN] Could not download Shizuku. Install manually from https://github.com/RikkaApps/Shizuku/releases/latest"
      rm -f "$tmp_apk"
      return 0
    fi
    rm -f "$tmp_apk"
  else
    echo "[OK] Shizuku is already installed."
  fi

  local has_start=""
  has_start="$("$ADB" shell "if [ -f ${SHIZUKU_START} ]; then echo YES; fi" 2>/dev/null | tr -d '\r' || true)"
  if [[ "$has_start" != "YES" ]]; then
    echo "Opening Shizuku once so it creates its starter script..."
    "$ADB" shell monkey -p "$SHIZUKU_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
    sleep 4
    has_start="$("$ADB" shell "if [ -f ${SHIZUKU_START} ]; then echo YES; fi" 2>/dev/null | tr -d '\r' || true)"
  fi

  if [[ "$has_start" == "YES" ]]; then
    echo "Starting Shizuku via ADB..."
    if "$ADB" shell sh "$SHIZUKU_START"; then
      echo "[OK] Shizuku started!"
    else
      echo "[WARN] Shizuku starter exited non-zero. Open Shizuku on your phone to check status."
    fi
  else
    echo "[INFO] Shizuku hasn't created start.sh yet. Open Shizuku once on your phone,"
    echo "       then re-run this script (or tap Start via Wireless Debugging inside Shizuku)."
  fi
}

if [[ "$SHIZUKU_MODE" == "yes" ]]; then
  install_and_start_shizuku
else
  echo "[SKIP] Skipping Shizuku setup. You can still use Normal Way or re-run with --with-shizuku."
fi

echo ""
echo "[5/5] Launching PK AUDIO ROUTER..."
"$ADB" shell monkey -p "$APP_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true

echo ""
echo "=============================================="
echo "  Done! Open PK AUDIO ROUTER on your phone:"
echo "  - Choose \"Normal Way\" first (built-in audio sharing), OR"
echo "  - Choose \"Shizuku Way\" and tap \"Connect 2 Devices\"."
echo ""
echo "  Android security note:"
echo "  - If you use Shizuku Way, tap \"Allow\" once on Shizuku's popup."
echo "  - Android stops Shizuku on reboot; re-run this script or start it"
echo "    inside Shizuku via Wireless Debugging after rebooting."
echo "=============================================="
