<div align="center">

# PK AUDIO ROUTER: Synchronized Multi-Device Bluetooth Audio Routing

<p>
  <img src="https://img.shields.io/badge/PLATFORM-WINDOWS%20%7C%20LINUX%20%7C%20ANDROID-F5B700?style=for-the-badge" alt="Platform: Windows | Linux | Android" />
  <img src="https://img.shields.io/badge/ENGINE-RUST%20%7C%20KOTLIN-B8C4D4?style=for-the-badge&logo=rust&logoColor=white" alt="Engine: Rust | Kotlin" />
  <img src="https://img.shields.io/badge/GUI-TAURI%202%20%7C%20COMPOSE-2D7FB8?style=for-the-badge&logo=tauri&logoColor=white" alt="GUI: Tauri 2 | Compose" />
</p>
<p>
  <img src="https://img.shields.io/badge/DOMAIN-MULTI--OUTPUT%20AUDIO-D63B3B?style=for-the-badge" alt="Domain: Multi-Output Audio" />
  <a href="https://github.com/pkpranav-projects/PK-AUDIO-ROUTER/releases/latest">
    <img src="https://img.shields.io/badge/RELEASE-V1.0.0-007EC6?style=for-the-badge" alt="Release: v1.0.0" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/LICENSE-GPL--3.0-E0B400?style=for-the-badge" alt="License: GPL-3.0" />
  </a>
</p>

<p>
  A lightweight, on-demand desktop app for <strong>Windows &amp; Linux</strong> that routes system audio simultaneously to two or more Bluetooth headphones, wired headsets, or speakers with per-device latency compensation, PI clock-drift correction, and linked volume sync.
</p>

<p>
  <a href="#architecture">Architecture</a> &bull;
  <a href="#features">Features</a> &bull;
  <a href="#installation">Installation</a> &bull;
  <a href="#usage">Usage</a> &bull;
  <a href="#build--test">Build &amp; Test</a> &bull;
  <a href="#diagnostics-cli">Diagnostics CLI</a> &bull;
  <a href="#attribution--license">Attribution</a>
</p>

</div>

---

## Architecture

Windows apps play audio into **VB-CABLE** (`CABLE Input`), which silently loops into `CABLE Output`. When **Listen Together** is turned on, PK AUDIO ROUTER captures `CABLE Output` via WASAPI, corrects clock drift between independent devices with adaptive PI resampling, applies per-device latency delay, EQ, and linked/independent volume control, and renders to up to **10 simultaneous outputs**.

```mermaid
flowchart LR
    Apps["Windows Apps\n(Browser, Games, Media)"] --> CableIn["CABLE Input\n(VB-CABLE Virtual Sink)"]
    CableIn --> CableOut["CABLE Output\n(WASAPI Capture)"]
    CableOut --> Engine["PK AUDIO ROUTER\nar-engine + ar-router\nPI Drift Correction · Delay Offset\nEQ / Preamp / Balance · Linked Volume"]
    Engine --> Out1["Bluetooth Headset 1\n(e.g. +120 ms offset)"]
    Engine --> Out2["Bluetooth Headset 2\n(e.g. +0 ms offset)"]
    Engine --> OutN["Wired / USB Speakers\n(Up to 10 outputs)"]
```

### Project Layout

| Path | Purpose |
| :--- | :--- |
| `crates/ar-engine` | WASAPI capture/render engine, ring buffers, PI drift resampling, delay lines, EQ/preamp/balance DSP, test tones, `IPolicyConfig` default-device control |
| `crates/ar-router` | High-level service managing hotplug, linked volume sync, idle parking when hidden/off, VB-CABLE visibility, comms mic guard, sound profiles, config & logs |
| `crates/ar-proto` | Diagnostics and prototyping CLI (`devices`, `tone`, `capture`, `default`, `volume`, `multi`, `router`, `visibility`) |
| `app/src-tauri` | Tauri 2 desktop shell, system tray, single-instance IPC, opt-in autostart & `Ctrl+Alt+D` hotkey, GitHub Releases self-updater (SHA-256 verified) |
| `app/src` | Svelte 5 UI (Deck, Devices, Sound/EQ, Profiles, Settings, Update dialogs) |
| `install.bat` & `scripts/setup.ps1` | Universal Windows 10/11 setup launcher and prerequisite automation |
| `install.sh` | Universal Linux setup launcher (apt/dnf/pacman/zypper/apk, PipeWire/PulseAudio, Desktop shortcut) |
| `android/` | Native Android Kotlin + Jetpack Compose app (`com.pkpranav.pkaudiorouter`, zero `INTERNET` permission, Tier 1 native/Auracast switcher + Tier 2 Shizuku combined routing) |
| `scripts/install-android.bat` / `.sh` | One-click ADB Phase 0 hardware probe & APK installer helpers |

---

## Features

- **Dual & Multi-Output Audio ("Listen Together")** — Stream system audio simultaneously to 2–10 Bluetooth, USB, or 3.5 mm outputs with independent `0–1000 ms` latency compensation so mismatched headsets stay in sync.
- **Linked Volume Sync (On by Default)** — Adjust one device slider to move all saved devices together via Windows endpoint volume (`IAudioEndpointVolume`). Toggle off anytime for independent per-device levels; mute stays per-device.
- **Adaptive Drift Correction & Sound Profiles** — Per-output PI resampling keeps independent audio clocks locked over long sessions, alongside per-device EQ, preamp, balance, and reusable Sound Profiles.
- **On-Demand, Zero-Waste Idle** — Audio capture and render threads run **only** while Listen Together is on. While hidden in the tray and off, the service blocks on its command channel with no 50 ms polling, no battery polling, no update network calls, and no audio work.
- **Opt-In Extras (Off by Default)** — Launch hidden in the tray on Windows sign-in and global hotkey `Ctrl+Alt+D` to toggle Listen Together from any app (**Settings → Startup**).
- **Safe Windows Housekeeping** — Restores your previous Windows default output on exit/crash, optionally hides VB-CABLE while Listen Together is off, and guards your communications microphone against Bluetooth takeover.
- **Manual-First Self-Updates** — Automatic GitHub update checks are **off by default** (**Settings → Updates**). Installed copies verify release size and GitHub's published SHA-256 digest before installing.

---

## Installation

### Option 1 — Clone & Run `install.bat` (Recommended)

```cmd
git clone https://github.com/pkpranav-projects/PK-AUDIO-ROUTER.git
cd PK-AUDIO-ROUTER
install.bat
```

`install.bat` (works on Windows 10 & 11, inside the repo or standalone) automatically:
1. Checks and installs **Microsoft Edge WebView2 Runtime** if missing (`winget` or Microsoft's Evergreen Bootstrapper).
2. Detects **VB-CABLE** (`Active`, `Disabled`, `NeedsReboot`, or `Missing`). If missing, it reuses a local package or downloads the latest unmodified official archive from [vb-audio.com/Cable](https://vb-audio.com/Cable/) and launches VB-Audio's own installer separately via UAC.
3. Stops any running copy cleanly, downloads and installs **PK AUDIO ROUTER** from the latest GitHub Release (verifying exact size and SHA-256), or falls back to a local build.
4. Creates an on-demand **Desktop shortcut** (`PK AUDIO ROUTER.lnk`, OneDrive-safe path) with default settings.

> **Why isn't VB-CABLE bundled inside the app?**
> VB-CABLE is donationware by VB-Audio ([www.vb-cable.com](https://www.vb-cable.com)). Its license explicitly prohibits integrating the package into another installer without the author's agreement, and because it is a Windows kernel audio driver, installing it always requires Administrator rights (UAC) and sometimes a reboot.

### Option 2 — Linux: Clone & Run `install.sh` (No VB-CABLE Needed)

```bash
git clone https://github.com/pkpranav-projects/PK-AUDIO-ROUTER.git
cd PK-AUDIO-ROUTER
chmod +x install.sh
./install.sh
```

`install.sh` auto-detects your distro (`apt`, `dnf`, `pacman`, `zypper`, `apk`) and:
1. Installs runtime dependencies (`pulseaudio-utils` / `libpulse`, `curl`, WebKitGTK 4.1, AppIndicator, FUSE) if missing.
2. Uses your built-in **PipeWire** (`pipewire-pulse`) or **PulseAudio** server to create a temporary null sink (`pk_audio_router_cable`) while Listen Together is on and remove it on off/exit — **zero VB-CABLE, zero driver install, zero reboot**.
3. Downloads the latest Linux release asset (`.AppImage` / binary with SHA-256 verification) or builds from source cleanly (`--build` forces a local source build).
4. Installs the app icon, App Menu entry (`~/.local/share/applications/pk-audio-router.desktop`), and clickable Desktop shortcut (`~/Desktop/PK AUDIO ROUTER.desktop`, marked trusted on GNOME).

### Option 3 — Android (Kotlin + Jetpack Compose, Offline)

PK AUDIO ROUTER for Android (`android/`, package `com.pkpranav.pkaudiorouter`, **no `INTERNET` permission**) opens with a 2-option chooser (**1. Normal Way** first, **2. Shizuku Way** second — switch anytime):
- **Normal Way (Zero-Hack)**: capability detector (LE Audio / Auracast source flags, simultaneous BT sinks), one-tap `MediaRouter2.showSystemOutputSwitcher()` (API 34+) for Samsung Dual Audio / Pixel Audio Sharing, and Bluetooth Settings fallback.
- **Shizuku Way (No Root, Android 12+)**: dynamically resolves `USAGE_MEDIA` strategy ID and calls `IAudioService.setPreferredDevicesForStrategy()` via Shizuku (`shell` UID `2000`) to route through AudioFlinger's `DuplicatingThread`, auto-selects 2 connected Bluetooth devices for one-tap **Connect 2 Devices**, with an on-demand foreground watcher (`Stop` action + auto-restore on disconnect) and `STREAM_MUSIC` volume sync + AVRCP Absolute Volume mismatch detection.
- **No false promises**: `DuplicatingThread` has no per-device delay slider (BT lags USB/wired by ~150–300 ms), and single-A2DP phones require LE Audio/Auracast earbuds, OEM Dual Audio, or a hardware dual-BT transmitter for 2× wireless headphones.

```powershell
# Windows (phone plugged in with USB Debugging)
# Pre-grants Bluetooth/notification permissions and optionally installs + starts Shizuku
scripts\install-android.bat
scripts\install-android.bat --with-shizuku

# Or build directly from source
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

### Option 4 — Manual Download

Grab the latest binaries from [**Releases (`v1.0.0`)**](https://github.com/pkpranav-projects/PK-AUDIO-ROUTER/releases/latest):

| File | Description |
| :--- | :--- |
| `PK-AUDIO-ROUTER_1.0.0_x64-setup.exe` | **Installer (recommended)** — per-user install (no admin required), Start menu entry, *Installed apps* uninstaller, and self-updates |
| `PKAudioRouter_1.0.0_x64-portable.exe` | **Portable** — single executable runnable from any folder (checks for updates, does not self-update) |

> **Requirements:** Windows 10 or 11 (64-bit) and [VB-CABLE](https://www.vb-cable.com). Release binaries are unsigned, so Windows SmartScreen may show a warning on first run (**More info → Run anyway**).

### Uninstall

Remove **PK AUDIO ROUTER** from Windows **Settings → Apps → Installed apps**. Before removing files, the uninstaller closes any running copy, restores your previous Windows default output, and re-enables VB-CABLE. Tick *Delete the application data* to remove settings and logs in `%APPDATA%\PKAudioRouter` (VB-CABLE remains installed).

---

## Usage

1. Pair and connect both Bluetooth headphones (or speakers) in Windows.
2. Open **PK AUDIO ROUTER** from your Desktop shortcut.
3. Click **Add device** and pick each output you want to include.
4. Toggle **Listen Together** **ON**.
   - **Link volume** is **on** by default — dragging either headphone's slider moves both together.
   - Use the **test tone / metronome** and adjust each device's **offset (ms)** until both pairs sound locked in sync.
5. Closing the window hides it to the system tray so routing keeps working silently; right-click the tray icon → **Quit PK AUDIO ROUTER** to stop and restore your previous Windows default output.

---

## Build & Test

```powershell
# Rust engine, router, CLI, and app tests
cargo build --workspace
cargo test --workspace --locked

# Desktop app (Tauri 2 + Svelte 5)
cd app
npm ci
npm run check
npx tauri build --no-bundle   # portable exe: target\release\pk-audio-router.exe
npx tauri build               # NSIS installer: target\release\bundle\nsis\
```

### Releasing

1. Bump `version` in `app/src-tauri/tauri.conf.json`, `app/src-tauri/Cargo.toml`, and `app/package.json`, and commit.
2. Push a matching tag `vx.y.z`.

The [Release workflow](.github/workflows/release.yml) validates that the tag matches `tauri.conf.json`, runs `cargo test --workspace --locked`, builds the NSIS installer and portable executable on `windows-latest`, and publishes the GitHub Release with SHA-256 digests.

---

## Diagnostics CLI

`ar-proto` provides direct command-line access to the underlying WASAPI engine for debugging and calibration.

### `devices`

List active (or `--all` including disabled/unplugged/not-present) render and capture endpoints with formats, periods, states, default role flags (`C` Console, `M` Multimedia, `X` Communications), and IDs.

```powershell
cargo run -p ar-proto -- devices
cargo run -p ar-proto -- devices --all
```

### `tone`

Play a deterministic test tone (`sine`, `click`, or `beep`) on a render device using an MMCSS-boosted shared-mode event-driven stream (clamped to at most `-6 dBFS`).

```powershell
cargo run -p ar-proto -- tone --device "CABLE Input" --kind sine --freq 1000 --level-db -20 --seconds 8
```

### `capture`

Capture 32-bit float audio from a capture endpoint, reporting per-interval peak/RMS levels, silent packets, discontinuities, optional endpoint volume, optional WAV recording, and clock drift (ppm vs QPC).

```powershell
cargo run -p ar-proto -- capture --device "CABLE Output" --seconds 5 --interval-ms 500
cargo run -p ar-proto -- capture --device "CABLE Output" --seconds 5 --show-volume "CABLE Input" --wav capture.wav
```

### `default`

Inspect, set, restore, or round-trip test Windows default audio endpoints using `IPolicyConfig` with JSON backup at `%APPDATA%\PKAudioRouter\proto-default-backup.json`.

```powershell
cargo run -p ar-proto -- default get
cargo run -p ar-proto -- default set "CABLE Input" --role all
cargo run -p ar-proto -- default restore
cargo run -p ar-proto -- default test "CABLE Input" --hold-seconds 5
```

### `volume`

Inspect or control endpoint volume/mute via `IAudioEndpointVolume`, simulate global volume keys via `SendInput`, or watch volume changes.

```powershell
cargo run -p ar-proto -- volume get "CABLE Input"
cargo run -p ar-proto -- volume set "CABLE Input" 75
cargo run -p ar-proto -- volume mute "CABLE Input" on
cargo run -p ar-proto -- volume key up --times 2 --interval-ms 150
cargo run -p ar-proto -- volume watch "CABLE Input" --seconds 30 --interval-ms 100
```

### `multi`

Route one source (`cable` capture or QPC-paced `tone`) simultaneously to 1–10 render devices with per-output latency offset (`0–1000 ms`), per-output volume (`0–100%`), optional `--follow-volume` master gain, adaptive PI drift resampling, CSV telemetry logging, and `--interactive` terminal UI. Use `--release` for real audio runs.

```powershell
# Cable source to two outputs with per-output latency offsets and volumes
cargo run --release -p ar-proto -- multi --source cable --source-device "CABLE Output" --out "Realtek,offset=120,vol=80" --out "NVIDIA,offset=0,vol=100" --interactive

# Click test to virtual cable
cargo run --release -p ar-proto -- multi --source tone --tone-kind click --out "CABLE Input" --seconds 10

# Silent drift measurement with CSV logging
cargo run --release -p ar-proto -- multi --source cable --out "Realtek" --silent --seconds 60 --log proto-logs/drift.csv

# Follow Windows master volume/mute of "CABLE Input"
cargo run --release -p ar-proto -- multi --source cable --source-device "CABLE Output" --follow-volume "CABLE Input" --out "Realtek,offset=40" --interactive
```

### Safety Notes

- **Audible playback (`tone`, `multi`)**: `tone` and `multi` play directly to selected render devices unless `--silent` is passed. With `--source cable`, `multi` refuses outputs sharing the same parenthesized device suffix as the capture source to prevent feedback loops.
- **System-modifying commands**: `default set/test/restore` change Windows default output roles (with backup/restore); `volume set/mute/key` modify endpoint volume/mute state.
- **Read-only commands**: `devices`, `default get`, `volume get`, `volume watch`, and `capture` do not modify system settings.

---

## Author

Maintained by [**PK (`pkpranav-projects`)**](https://github.com/pkpranav-projects).

## Attribution & License

Licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).

- Forked from [Audio Router](https://github.com/MaRCoilBRaZ/AudioRouter) by **MaRCoilBRaZ** (GPL-3.0).
- `IPolicyConfig` vtable layout adapted from [com-policy-config](https://github.com/sidit77/com-policy-config) (MIT).
- Virtual audio routing on Windows uses [VB-CABLE](https://www.vb-cable.com) by **VB-Audio / Vincent Burel** (donationware — all participations are welcome; not bundled in this repository).
- Android combined-routing architecture inspired by [xTudoS/dual-audio](https://github.com/xTudoS/dual-audio) (GPL-3.0), [CocoCopi/dualaudio](https://github.com/CocoCopi/dualaudio) (GPL-3.0), and [Shizuku](https://github.com/RikkaApps/Shizuku).
