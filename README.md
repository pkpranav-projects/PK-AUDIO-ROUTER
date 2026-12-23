# PK AUDIO ROUTER

PK AUDIO ROUTER plays the same Windows audio on two or more headphones and speakers at once, in
sync ("Listen Together"). Windows plays into VB-CABLE (`CABLE Input`); PK AUDIO ROUTER captures
`CABLE Output` with WASAPI and sends it to every output you add, each with its own latency offset
(and its own or linked volume).

It is a fork of [Audio Router](https://github.com/MaRCoilBRaZ/AudioRouter) by MaRCoilBRaZ, licensed
under GPL-3.0.

## Features

- **Two (or more) outputs at once** — apply a Bluetooth-headset latency offset and hear both pairs
  in sync.
- **Linked volume sync** (on by default) — moving one headphone's volume moves every saved
  device together. Turn the switch off for independent per-device volumes. Per-device mute stays
  independent.
- **Per-device latency offset**, EQ / preamp / balance, and Sound Profiles.
- **On-demand** — the audio engine (capture + output threads) runs only while **Listen Together**
  is on. While it is off and the window is hidden to the tray, the app does no periodic polling,
  no battery polling, no update requests, and no audio work.
- **Opt-in extras, off by default** — start hidden in the tray when you sign in to Windows, and
  the global hotkey `Ctrl+Alt+D` to toggle Listen Together from any app (Settings → Startup).
- **Tray** — closing the window hides it to the tray; Quit turns Listen Together off and restores
  your previous Windows default output.
- **VB-CABLE housekeeping** — hides VB-CABLE while off (optional), restores your previous default
  output, and guards your communications microphone against Bluetooth takeover.

## Download and install

### Universal Windows Setup (`install.bat`) — easiest

Download and double-click **`install.bat`** (it works on Windows 10 and 11, either inside this repo
or standalone — standalone copies automatically fetch `scripts/setup.ps1`):

1. Checks and installs **Microsoft Edge WebView2 Runtime** if missing (`winget` or Microsoft's
   Evergreen Bootstrapper).
2. Checks **VB-CABLE** (`www.vb-cable.com`, donationware). If missing, it locates a local
   `VBCABLE_Driver_Pack*.zip` or downloads the unmodified official package and launches VB-Audio's
   own installer separately (per VB-Audio's license terms, VB-CABLE is not bundled or integrated).
3. Installs **PK AUDIO ROUTER** from a local `*_x64-setup.exe`, the latest GitHub Release (with
   size and SHA-256 verification), or a local `target\release\pk-audio-router.exe` fallback.
4. Creates a **Desktop shortcut** (`PK AUDIO ROUTER.lnk`) with on-demand defaults: Listen Together
   stays **off** until clicked, **Linked volume** is **on**, and auto-start / `Ctrl+Alt+D` are **off**.

### Manual download

Get the latest version from the
[Releases page](https://github.com/pkpranav-projects/PK-AUDIO-ROUTER/releases/latest):

- **`PK-AUDIO-ROUTER_<version>_x64-setup.exe`** (recommended): installs PK AUDIO ROUTER for your
  Windows user, with no administrator rights, and adds it to the Start menu and *Installed apps*.
- **`PKAudioRouter_<version>_x64-portable.exe`**: a single exe that runs from any folder. It tells
  you when a new version is out but does not update itself.

Requirements: Windows 10 or 11 (64-bit) and [VB-CABLE](https://www.vb-cable.com) (donationware by
VB-Audio — all participations are welcome). The installer is not code-signed, so SmartScreen may
warn you the first time (**More info → Run anyway**).

### Updates

Automatic checks are **off by default** unless you turn them on in **Settings → Updates**. Use
**Check now** at any time. When enabled, the installed app checks GitHub 15 seconds after start and
once a day, downloads a new version in the background, and shows **Restart to update** (Home,
Settings, tray menu). Nothing installs until you choose it. If Listen Together is on, the app asks
first and turns it back on after the update.

The app reads the latest release from the GitHub API and downloads its `_x64-setup.exe` over HTTPS.
Before installing it checks the file's size and the SHA-256 digest GitHub publishes for it.

### Uninstall

Use *Installed apps* in Windows Settings. The uninstaller first puts Windows audio back as it was:
it closes PK AUDIO ROUTER, restores your previous default output and turns VB-CABLE back on. Tick
*Delete the application data* to also remove settings in `%APPDATA%\PKAudioRouter`. VB-CABLE itself
stays installed.

## Build & Test

```powershell
cargo build --workspace
cargo test --workspace

# Desktop app (Tauri 2 + Svelte 5)
cd app
npm ci
npx tauri build --no-bundle   # exe only: target\release\pk-audio-router.exe
```

`npx tauri build` also creates the NSIS installer in `target\release\bundle\nsis`.

## Releasing

1. Set the new version in `app/src-tauri/tauri.conf.json` (and the matching `version` in
   `app/src-tauri/Cargo.toml` and `app/package.json`), commit it.
2. Tag the commit `vx.y.z` and push the tag.

The [Release workflow](.github/workflows/release.yml) checks that the tag matches the version, runs
the tests, builds the installer with [tauri-action](https://github.com/tauri-apps/tauri-action), and
publishes the release with the installer and portable exe. Installed copies find the new installer
through the GitHub API.

## Diagnostics CLI (`ar-proto`)

`ar-proto` is the command-line tool used to prototype and test the audio engine.

### `devices`

List active (or `--all` including disabled/unplugged/not-present) render and capture endpoints with
formats, periods, states, default role flags (`C` Console, `M` Multimedia, `X` Communications), and
IDs.

```powershell
cargo run -p ar-proto -- devices
cargo run -p ar-proto -- devices --all
```

### `tone`

Play a deterministic test tone (`sine`, `click`, or `beep`) on a render device using an
MMCSS-boosted shared-mode event-driven stream. Output level is clamped to at most `-6 dBFS`.

```powershell
cargo run -p ar-proto -- tone --device "CABLE Input" --kind sine --freq 1000 --level-db -20 --seconds 8
```

### `capture`

Capture 32-bit float audio from a capture endpoint, reporting per-interval peak/RMS levels, silent
packets, discontinuities, optional endpoint volume, optional 32-bit float WAV recording, and clock
drift (ppm vs QPC).

```powershell
cargo run -p ar-proto -- capture --device "CABLE Output" --seconds 5 --interval-ms 500
cargo run -p ar-proto -- capture --device "CABLE Output" --seconds 5 --show-volume "CABLE Input" --wav capture.wav
```

### `default`

Inspect, set, restore, or round-trip test Windows default audio endpoints using `IPolicyConfig`
with JSON backup at `%APPDATA%\PKAudioRouter\proto-default-backup.json`.

```powershell
cargo run -p ar-proto -- default get
cargo run -p ar-proto -- default set "CABLE Input" --role all
cargo run -p ar-proto -- default restore
cargo run -p ar-proto -- default test "CABLE Input" --hold-seconds 5
```

### `volume`

Inspect or control endpoint volume/mute via `IAudioEndpointVolume`, simulate global volume keys
via `SendInput`, or watch volume changes.

```powershell
cargo run -p ar-proto -- volume get "CABLE Input"
cargo run -p ar-proto -- volume set "CABLE Input" 75
cargo run -p ar-proto -- volume mute "CABLE Input" on
cargo run -p ar-proto -- volume key up --times 2 --interval-ms 150
cargo run -p ar-proto -- volume watch "CABLE Input" --seconds 30 --interval-ms 100
```

### `multi`

Route one source (`cable` capture or deterministic QPC-paced `tone`) simultaneously to 1..10 render
devices with per-output latency offset (`0..1000 ms`), per-output volume (`0..100%`), optional
`--follow-volume` master gain, adaptive PI resampling for clock drift correction, CSV telemetry
logging, and an optional `--interactive` terminal UI. Use release builds (`--release`) for real
audio runs.

```powershell
# Cable source to two outputs with per-output latency offsets and volumes
cargo run --release -p ar-proto -- multi --source cable --source-device "CABLE Output" --out "Realtek,offset=120,vol=80" --out "NVIDIA,offset=0,vol=100" --interactive

# Tone click test to virtual cable
cargo run --release -p ar-proto -- multi --source tone --tone-kind click --out "CABLE Input" --seconds 10

# Silent drift measurement with CSV logging (DSP pipeline active, zeros written at final output)
cargo run --release -p ar-proto -- multi --source cable --out "Realtek" --silent --seconds 60 --log proto-logs/drift.csv

# Follow Windows master volume/mute of "CABLE Input" while routing cable audio
cargo run --release -p ar-proto -- multi --source cable --source-device "CABLE Output" --follow-volume "CABLE Input" --out "Realtek,offset=40" --interactive
```

## Safety

- **Audible playback (`tone`, `multi`)**: `tone` and `multi` play audio directly to the selected
  render device(s); `multi` is audible unless `--silent` is passed. Always target `"CABLE Input"` or
  `"CABLE In 16ch"` when testing silently; targeting real speakers or headphones produces audible
  sound (without `--silent`). With `--source cable`, `multi` automatically refuses outputs sharing
  the same parenthesized device suffix as the capture source to prevent feedback loops.
- **System-modifying commands**:
  - `default set`, `default test`, and `default restore` modify the Windows default output device
    across system roles (with backup/restore).
  - `volume set`, `volume mute`, and `volume key` modify Windows endpoint volume/mute state (and
    `volume key` affects whichever endpoint Windows currently routes volume keys to).
- **Read-only commands**: `devices`, `default get`, `volume get`, `volume watch`, and `capture` do
  not alter system settings.

## Attribution and License

GPL-3.0. See [LICENSE](LICENSE). This project is a fork of
[Audio Router](https://github.com/MaRCoilBRaZ/AudioRouter) by MaRCoilBRaZ; the `IPolicyConfig` vtable
layout is adapted from [com-policy-config](https://github.com/sidit77/com-policy-config) (MIT).
