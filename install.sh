#!/usr/bin/env bash
# Universal Linux setup script for PK AUDIO ROUTER.
# Works across Debian/Ubuntu/Mint/Pop!_OS, Fedora/RHEL, Arch/Manjaro/EndeavourOS,
# openSUSE, and Alpine. No VB-CABLE needed on Linux (uses PipeWire or PulseAudio).
#
# Usage:
#   ./install.sh              # Install runtime deps, app, menu entry, and Desktop shortcut
#   ./install.sh --build      # Build from source locally instead of downloading a release
#   ./install.sh --dry-run    # Print what would be done without modifying the system
#   ./install.sh --no-launch  # Do not prompt to launch the app at the end

set -euo pipefail

REPO_OWNER="pkpranav-projects"
REPO_NAME="PK-AUDIO-ROUTER"
REPO_URL="https://github.com/${REPO_OWNER}/${REPO_NAME}"
RELEASES_API="https://api.github.com/repos/${REPO_OWNER}/${REPO_NAME}/releases/latest"
RELEASES_URL="${REPO_URL}/releases/latest"

DRY_RUN=0
NO_LAUNCH=0
FORCE_BUILD=0

for arg in "$@"; do
  case "$arg" in
    --dry-run)   DRY_RUN=1 ;;
    --no-launch) NO_LAUNCH=1 ;;
    --build)     FORCE_BUILD=1 ;;
    -h|--help)
      sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    *)
      echo "Unknown option: $arg (use --help for options)" >&2
      exit 2
      ;;
  esac
done

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$SCRIPT_DIR"
APP_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/pk-audio-router"
BIN_DIR="${HOME}/.local/bin"
ICON_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/icons/hicolor/128x128/apps"
APPS_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/applications"
DESKTOP_DIR="$(command -v xdg-user-dir >/dev/null 2>&1 && xdg-user-dir DESKTOP 2>/dev/null || echo "$HOME/Desktop")"
APP_BIN="${BIN_DIR}/pk-audio-router"
ICON_PATH="${ICON_DIR}/pk-audio-router.png"

SUDO=""
if [[ "${EUID:-$(id -u)}" -ne 0 ]] && command -v sudo >/dev/null 2>&1; then
  SUDO="sudo"
fi

step() { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
ok()   { printf '    \033[1;32m[OK]\033[0m %s\n' "$*"; }
warn() { printf '    \033[1;33m[WARN]\033[0m %s\n' "$*"; }
info() { printf '    %s\n' "$*"; }

detect_pm() {
  if command -v apt-get >/dev/null 2>&1; then echo "apt"
  elif command -v dnf >/dev/null 2>&1; then echo "dnf"
  elif command -v pacman >/dev/null 2>&1; then echo "pacman"
  elif command -v zypper >/dev/null 2>&1; then echo "zypper"
  elif command -v apk >/dev/null 2>&1; then echo "apk"
  else echo "unknown"
  fi
}

install_runtime_deps() {
  local pm="$1"
  local need_install=0
  for cmd in pactl parec pacat curl; do
    if ! command -v "$cmd" >/dev/null 2>&1; then
      need_install=1
      break
    fi
  done
  if [[ "$need_install" -eq 0 ]]; then
    ok "Core audio and download tools already installed (pactl, parec, pacat, curl)."
    return 0
  fi

  if [[ "$DRY_RUN" -eq 1 ]]; then
    info "Would install runtime dependencies via package manager: $pm"
    return 0
  fi

  case "$pm" in
    apt)
      info "Installing runtime packages via apt-get..."
      $SUDO apt-get update -qq
      $SUDO apt-get install -y pulseaudio-utils curl ca-certificates desktop-file-utils libwebkit2gtk-4.1-0 libayatana-appindicator3-1 librsvg2-2 libfuse2t64 || \
      $SUDO apt-get install -y pulseaudio-utils curl ca-certificates desktop-file-utils libwebkit2gtk-4.1-0 libayatana-appindicator3-1 librsvg2-2 libfuse2 || \
      $SUDO apt-get install -y pulseaudio-utils curl ca-certificates desktop-file-utils
      ;;
    dnf)
      info "Installing runtime packages via dnf..."
      $SUDO dnf install -y pulseaudio-utils curl ca-certificates desktop-file-utils webkit2gtk4.1 libappindicator-gtk3 librsvg2 fuse-libs
      ;;
    pacman)
      info "Installing runtime packages via pacman..."
      $SUDO pacman -Sy --needed --noconfirm libpulse curl ca-certificates desktop-file-utils webkit2gtk-4.1 libayatana-appindicator librsvg fuse2
      ;;
    zypper)
      info "Installing runtime packages via zypper..."
      $SUDO zypper --non-interactive install pulseaudio-utils curl ca-certificates desktop-file-utils libwebkit2gtk-4_1-0 libayatana-appindicator3-1 librsvg-2-2 libfuse2
      ;;
    apk)
      info "Installing runtime packages via apk..."
      $SUDO apk add --no-cache pulseaudio-utils curl ca-certificates desktop-file-utils webkit2gtk-4.1 libayatana-appindicator librsvg fuse
      ;;
    *)
      warn "Unknown package manager. Please ensure pactl, parec, pacat, curl, WebKitGTK 4.1, and libayatana-appindicator are installed."
      ;;
  esac
}

install_build_deps() {
  local pm="$1"
  if [[ "$DRY_RUN" -eq 1 ]]; then
    info "Would install Tauri/Rust build dependencies via package manager: $pm"
    return 0
  fi

  case "$pm" in
    apt)
      info "Installing Tauri build dependencies via apt-get..."
      $SUDO apt-get update -qq
      $SUDO apt-get install -y build-essential pkg-config curl libssl-dev libgtk-3-dev libwebkit2gtk-4.1-dev libayatana-appindicator3-dev librsvg2-dev libsoup-3.0-dev libjavascriptcoregtk-4.1-dev libxdo-dev patchelf pulseaudio-utils
      ;;
    dnf)
      info "Installing Tauri build dependencies via dnf..."
      $SUDO dnf install -y gcc gcc-c++ make pkgconf-pkg-config curl openssl-devel gtk3-devel webkit2gtk4.1-devel libayatana-appindicator-gtk3-devel librsvg2-devel libsoup3-devel xdotool-devel pulseaudio-utils
      ;;
    pacman)
      info "Installing Tauri build dependencies via pacman..."
      $SUDO pacman -Sy --needed --noconfirm base-devel pkgconf curl openssl gtk3 webkit2gtk-4.1 libayatana-appindicator librsvg libsoup3 xdotool libpulse
      ;;
    zypper)
      info "Installing Tauri build dependencies via zypper..."
      $SUDO zypper --non-interactive install -t pattern devel_basis
      $SUDO zypper --non-interactive install pkg-config curl libopenssl-devel gtk3-devel webkit2gtk3-soup2-devel libayatana-appindicator3-devel librsvg-devel pulseaudio-utils || \
      $SUDO zypper --non-interactive install pkg-config curl libopenssl-devel gtk3-devel webkit2gtk4_1-devel libayatana-appindicator3-devel librsvg-devel pulseaudio-utils
      ;;
    apk)
      info "Installing Tauri build dependencies via apk..."
      $SUDO apk add --no-cache build-base pkgconf curl openssl-dev gtk+3.0-dev webkit2gtk-4.1-dev libayatana-appindicator-dev librsvg-dev libsoup3-dev pulseaudio-utils
      ;;
    *)
      warn "Unknown package manager; assuming Tauri build dependencies are already installed."
      ;;
  esac

  if ! command -v cargo >/dev/null 2>&1; then
    info "Installing Rust toolchain via rustup..."
    curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y
    # shellcheck disable=SC1091
    source "$HOME/.cargo/env"
  fi

  if ! command -v npm >/dev/null 2>&1; then
    info "Node.js/npm missing — installing via package manager..."
    case "$pm" in
      apt)    $SUDO apt-get install -y nodejs npm ;;
      dnf)    $SUDO dnf install -y nodejs npm ;;
      pacman) $SUDO pacman -Sy --needed --noconfirm nodejs npm ;;
      zypper) $SUDO zypper --non-interactive install nodejs npm ;;
      apk)    $SUDO apk add --no-cache nodejs npm ;;
      *)      warn "Please install Node.js 20+ and npm, then re-run ./install.sh." ; exit 1 ;;
    esac
  fi
}

fetch_release_asset() {
  local tmp_dir
  tmp_dir="$(mktemp -d)"
  local api_json="${tmp_dir}/release.json"
  local http_code
  http_code="$(curl -sSL -w '%{http_code}' -H 'Accept: application/vnd.github+json' -H 'User-Agent: PKAudioRouter-Setup/1.0' -o "$api_json" "$RELEASES_API" || echo "000")"
  if [[ "$http_code" != "200" ]]; then
    rm -rf "$tmp_dir"
    return 1
  fi

  local parsed=""
  if command -v python3 >/dev/null 2>&1; then
    parsed="$(python3 - "$api_json" <<'PY'
import json, sys
data = json.load(open(sys.argv[1], 'r', encoding='utf-8'))
assets = data.get('assets') or []
for suffix in ('.AppImage', '_linux_x86_64', '-x86_64-linux'):
    for a in assets:
        name = a.get('name', '')
        url = a.get('browser_download_url', '')
        if suffix in name and url.startswith('https://'):
            digest = a.get('digest') or ''
            size = str(a.get('size') or 0)
            print(f"{name}\t{url}\t{size}\t{digest}")
            sys.exit(0)
sys.exit(1)
PY
)" || true
  fi

  if [[ -z "$parsed" ]]; then
    rm -rf "$tmp_dir"
    return 1
  fi

  local name url size digest
  IFS=$'\t' read -r name url size digest <<< "$parsed"
  local out_file="${tmp_dir}/${name}"
  info "Downloading ${name}..."
  curl -fsSL -H 'User-Agent: PKAudioRouter-Setup/1.0' -o "$out_file" "$url"

  if [[ "$size" =~ ^[0-9]+$ ]] && [[ "$size" -gt 0 ]]; then
    local actual_size
    actual_size="$(wc -c < "$out_file" | tr -d ' ')"
    if [[ "$actual_size" != "$size" ]]; then
      warn "Size mismatch for ${name} (${actual_size} != ${size})."
      rm -rf "$tmp_dir"
      return 1
    fi
  fi

  if [[ "$digest" == sha256:* ]] && command -v sha256sum >/dev/null 2>&1; then
    local expected="${digest#sha256:}"
    local actual
    actual="$(sha256sum "$out_file" | awk '{print tolower($1)}')"
    expected="$(printf '%s' "$expected" | tr '[:upper:]' '[:lower:]')"
    if [[ "$actual" != "$expected" ]]; then
      warn "SHA-256 mismatch for ${name}."
      rm -rf "$tmp_dir"
      return 1
    fi
    ok "Verified SHA-256 for ${name}."
  fi

  mkdir -p "$APP_DIR" "$BIN_DIR"
  if [[ "$name" == *.AppImage ]]; then
    local dest="${APP_DIR}/PK-AUDIO-ROUTER.AppImage"
    mv "$out_file" "$dest"
    chmod +x "$dest"
    cat > "$APP_BIN" <<WRAP
#!/usr/bin/env bash
if [[ -e /dev/fuse ]] && command -v fusermount >/dev/null 2>&1 || command -v fusermount3 >/dev/null 2>&1; then
  exec "${dest}" "\$@"
else
  APPIMAGE_EXTRACT_AND_RUN=1 exec "${dest}" "\$@"
fi
WRAP
    chmod +x "$APP_BIN"
  else
    mv "$out_file" "$APP_BIN"
    chmod +x "$APP_BIN"
  fi
  rm -rf "$tmp_dir"
  return 0
}

build_from_source() {
  local pm="$1"
  if [[ ! -f "${REPO_ROOT}/app/src-tauri/Cargo.toml" ]]; then
    warn "Source files not found in ${REPO_ROOT}. Clone ${REPO_URL} first."
    exit 1
  fi
  install_build_deps "$pm"
  info "Building PK AUDIO ROUTER from source (first build may take a few minutes)..."
  (
    cd "${REPO_ROOT}/app"
    npm ci
    npx tauri build --no-bundle
  )
  mkdir -p "$BIN_DIR"
  cp "${REPO_ROOT}/target/release/pk-audio-router" "$APP_BIN"
  chmod +x "$APP_BIN"
}

stop_running_app() {
  if [[ -x "$APP_BIN" ]] && pgrep -f 'pk-audio-router' >/dev/null 2>&1; then
    info "Stopping running PK AUDIO ROUTER instance..."
    pkill -TERM -f 'pk-audio-router' >/dev/null 2>&1 || true
    sleep 1
  fi
}

install_desktop_entries() {
  mkdir -p "$ICON_DIR" "$APPS_DIR"
  local src_icon="${REPO_ROOT}/app/src-tauri/icons/128x128.png"
  if [[ -f "$src_icon" ]]; then
    cp "$src_icon" "$ICON_PATH"
  elif command -v curl >/dev/null 2>&1; then
    curl -fsSL "https://raw.githubusercontent.com/${REPO_OWNER}/${REPO_NAME}/main/app/src-tauri/icons/128x128.png" -o "$ICON_PATH" || true
  fi

  local desktop_entry="[Desktop Entry]
Type=Application
Name=PK AUDIO ROUTER
Comment=Play Linux audio on two or more Bluetooth headphones at once
Exec=${APP_BIN}
Icon=${ICON_PATH}
Terminal=false
Categories=AudioVideo;Audio;Mixer;
StartupWMClass=pk-audio-router
"
  printf '%s' "$desktop_entry" > "${APPS_DIR}/pk-audio-router.desktop"
  chmod +x "${APPS_DIR}/pk-audio-router.desktop"

  if [[ -d "$DESKTOP_DIR" ]]; then
    local desk_file="${DESKTOP_DIR}/PK AUDIO ROUTER.desktop"
    printf '%s' "$desktop_entry" > "$desk_file"
    chmod +x "$desk_file"
    if command -v gio >/dev/null 2>&1; then
      gio set "$desk_file" metadata::trusted true >/dev/null 2>&1 || true
    fi
    ok "Desktop shortcut ready: ${desk_file}"
  else
    warn "Desktop directory (${DESKTOP_DIR}) does not exist; skipping Desktop shortcut."
  fi

  if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database "$APPS_DIR" >/dev/null 2>&1 || true
  fi
  ok "App menu entry ready: ${APPS_DIR}/pk-audio-router.desktop"
}

echo "============================================================"
echo "  PK AUDIO ROUTER - Universal Linux Setup"
echo "============================================================"
[[ "$DRY_RUN" -eq 1 ]] && info "(Dry-run mode: no changes will be made)"

PM="$(detect_pm)"
info "Detected package manager: ${PM}"

step "[1/4] Checking runtime dependencies"
install_runtime_deps "$PM"

step "[2/4] Checking PipeWire / PulseAudio"
if command -v pactl >/dev/null 2>&1 && pactl info >/dev/null 2>&1; then
  SERVER_NAME="$(pactl info 2>/dev/null | sed -n 's/^Server Name: //p' | head -n 1 || true)"
  ok "Audio server ready: ${SERVER_NAME:-PipeWire/PulseAudio} (no VB-CABLE needed on Linux!)."
else
  warn "Could not reach PipeWire/PulseAudio right now. Make sure pipewire-pulse or pulseaudio is running in your desktop session."
fi

step "[3/4] Installing PK AUDIO ROUTER"
APP_STATUS="Skipped"
if [[ "$DRY_RUN" -eq 1 ]]; then
  if [[ "$FORCE_BUILD" -eq 1 ]]; then
    info "Would build from source and install to ${APP_BIN}"
    APP_STATUS="Would build from source"
  elif [[ -f "${REPO_ROOT}/target/release/pk-audio-router" ]]; then
    info "Would install local binary from ${REPO_ROOT}/target/release/pk-audio-router to ${APP_BIN}"
    APP_STATUS="Would install local binary"
  else
    info "Would check GitHub Releases (${RELEASES_API}) for Linux AppImage/binary, else build from source."
    APP_STATUS="Would fetch or build"
  fi
else
  stop_running_app
  if [[ "$FORCE_BUILD" -eq 1 ]]; then
    build_from_source "$PM"
    APP_STATUS="Built from source (${APP_BIN})"
  elif [[ -f "${REPO_ROOT}/target/release/pk-audio-router" ]]; then
    mkdir -p "$BIN_DIR"
    cp "${REPO_ROOT}/target/release/pk-audio-router" "$APP_BIN"
    chmod +x "$APP_BIN"
    ok "Installed local binary to ${APP_BIN}"
    APP_STATUS="Installed local binary"
  elif fetch_release_asset; then
    ok "Installed release binary to ${APP_BIN}"
    APP_STATUS="Installed from GitHub Release"
  else
    info "No prebuilt Linux release asset found yet; building from source..."
    build_from_source "$PM"
    APP_STATUS="Built from source (${APP_BIN})"
  fi
fi

step "[4/4] Setting up App Menu & Desktop shortcut"
if [[ "$DRY_RUN" -eq 1 ]]; then
  info "Would install icon to ${ICON_PATH}"
  info "Would create ${APPS_DIR}/pk-audio-router.desktop"
  info "Would create ${DESKTOP_DIR}/PK AUDIO ROUTER.desktop"
else
  install_desktop_entries
fi

echo ""
echo "============================================================"
echo "  Setup Summary"
echo "============================================================"
echo "  Package Manager  : ${PM}"
echo "  PK AUDIO ROUTER  : ${APP_STATUS}"
echo "  Launcher         : ${APP_BIN}"
echo "  Desktop Shortcut : ${DESKTOP_DIR}/PK AUDIO ROUTER.desktop"
echo ""
info "Linux uses built-in PipeWire/PulseAudio null sinks — zero VB-CABLE needed."
info "Defaults: on-demand (Listen Together OFF until clicked), Linked volume ON,"
info "          auto-start & Ctrl+Alt+D hotkey OFF."

if [[ "$DRY_RUN" -eq 0 ]] && [[ "$NO_LAUNCH" -eq 0 ]] && [[ -n "${DISPLAY:-}${WAYLAND_DISPLAY:-}" ]]; then
  echo ""
  read -r -p "Launch PK AUDIO ROUTER now? (Y/n) " reply || reply="n"
  if [[ -z "$reply" || "$reply" =~ ^[Yy] ]]; then
    nohup "$APP_BIN" >/dev/null 2>&1 &
    ok "Launched PK AUDIO ROUTER."
  fi
fi
