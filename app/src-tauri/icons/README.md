# App & Tray Icons

All raster icons in this directory are generated from the single vector source [`icon.svg`](./icon.svg):
a `#0F1B33` rounded square with two `#4FD1C5` earcups joined by an `#E6EDF7` headband, a linked-volume
dot, and the `PK` mark.

Only the Windows-used icons (`32x32.png`, `128x128.png`, `128x128@2x.png`, `icon.ico`) and the two
32x32 tray icons (`tray-off.png`, `tray-on.png`) are retained in this folder.

## Commands used

App & Windows icons (generated via Tauri CLI, then non-Windows `android/`, `ios/`, `icon.icns`,
`Square*.png`, `StoreLogo.png`, `64x64.png`, and `icon.png` removed):

```sh
cd app
npx tauri icon src-tauri/icons/icon.svg
```

System tray icons were generated from the `32x32.png` app icon with a PowerShell `System.Drawing`
script that overlays a small indicator dot in the top-right corner:

- `tray-on.png` — green dot `#5BE36B` (Listen Together on).
- `tray-off.png` — grey dot `#788296` (Listen Together off).

```powershell
Add-Type -AssemblyName System.Drawing
$src = [System.Drawing.Image]::FromFile("32x32.png")
# For each mode: draw $src onto a 32x32 bitmap, fill a 10x10 dot at (20, 2) with the state colour
# plus a 2 px dark outline, save as tray-on.png / tray-off.png.
```
