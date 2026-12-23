<#
.SYNOPSIS
    Universal Windows 10/11 setup script for PK AUDIO ROUTER.
    Clone the repo and run install.bat to get a ready-to-use app:
      1. Checks/installs Microsoft Edge WebView2 Runtime if missing.
      2. Checks VB-CABLE (Active / Disabled / Missing). If missing, locates a local
         package or fetches the latest unmodified official VB-CABLE zip from VB-Audio
         and launches its own installer separately as Administrator (per license terms).
      3. Installs PK AUDIO ROUTER from a local setup exe, the latest GitHub Release
         (with size & SHA-256 verification), a local portable build, or a source build.
      4. Ensures a Desktop shortcut exists with default on-demand behavior.

.PARAMETER DryRun
    Detect prerequisites and print what would be done without modifying the system.

.PARAMETER NoLaunch
    Do not prompt to launch PK AUDIO ROUTER at the end.
#>
[CmdletBinding()]
param(
    [switch]$DryRun,
    [switch]$NoLaunch
)

$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$RepoOwner       = 'pkpranav-projects'
$RepoName        = 'PK-AUDIO-ROUTER'
$RepoUrl         = "https://github.com/$RepoOwner/$RepoName"
$ReleasesUrl     = "$RepoUrl/releases/latest"
$ReleasesApi     = "https://api.github.com/repos/$RepoOwner/$RepoName/releases/latest"
$VbCablePage     = 'https://vb-audio.com/Cable/'
$VbCableFallback = 'https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack46.zip'
$WebView2Url     = 'https://go.microsoft.com/fwlink/p/?LinkId=2124703'
$WebView2Guid    = '{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}'

$RepoRoot = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path -LiteralPath (Join-Path $RepoRoot 'README.md'))) {
    $RepoRoot = (Get-Location).Path
}

function Write-Step([string]$Msg) { Write-Host "`n==> $Msg" -ForegroundColor Cyan }
function Write-Ok([string]$Msg)   { Write-Host "    [OK] $Msg" -ForegroundColor Green }
function Write-Warn([string]$Msg) { Write-Host "    [WARN] $Msg" -ForegroundColor Yellow }
function Write-Info([string]$Msg) { Write-Host "    $Msg" -ForegroundColor Gray }

function Get-WebView2Version {
    $keys = @(
        "HKLM:\SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients\$WebView2Guid",
        "HKLM:\SOFTWARE\Microsoft\EdgeUpdate\Clients\$WebView2Guid",
        "HKCU:\Software\Microsoft\EdgeUpdate\Clients\$WebView2Guid"
    )
    foreach ($k in $keys) {
        $prop = Get-ItemProperty -Path $k -ErrorAction SilentlyContinue
        if ($prop -and $prop.pv -and $prop.pv -ne '0.0.0.0') {
            return $prop.pv
        }
    }
    return $null
}

function Get-VbCableState {
    # Returns: 'Active', 'Disabled', 'NeedsReboot', or 'Missing'
    $media = @(Get-PnpDevice -Class MEDIA -ErrorAction SilentlyContinue |
        Where-Object { $_.FriendlyName -match 'VB-Audio Virtual Cable' })
    $eps = @(Get-PnpDevice -Class AudioEndpoint -ErrorAction SilentlyContinue |
        Where-Object { $_.FriendlyName -match 'CABLE (Input|Output)' })

    if ($eps | Where-Object { $_.Status -eq 'OK' }) { return 'Active' }
    if ($eps.Count -gt 0) { return 'Disabled' }
    if ($media.Count -gt 0) { return 'NeedsReboot' }
    return 'Missing'
}

function Get-LatestVbCableUrl {
    try {
        $resp = Invoke-WebRequest -UseBasicParsing -Uri $VbCablePage -TimeoutSec 20
        $matches = [regex]::Matches($resp.Content, 'https://download\.vb-audio\.com/Download_CABLE/VBCABLE_Driver_Pack(\d+)\.zip')
        $best = $matches | ForEach-Object {
            [PSCustomObject]@{ Num = [int]$_.Groups[1].Value; Url = $_.Value }
        } | Sort-Object Num -Descending | Select-Object -First 1
        if ($best -and $best.Url) { return $best.Url }
    } catch {
        # Fallback cleanly to known official pack URL.
    }
    return $VbCableFallback
}

function Find-InstalledExe {
    $candidates = @(
        (Join-Path $env:LOCALAPPDATA 'PK AUDIO ROUTER\pk-audio-router.exe'),
        (Join-Path $env:LOCALAPPDATA 'Programs\PK AUDIO ROUTER\pk-audio-router.exe'),
        (Join-Path $env:ProgramFiles 'PK AUDIO ROUTER\pk-audio-router.exe')
    )
    foreach ($c in $candidates) {
        if ($c -and (Test-Path -LiteralPath $c)) {
            return $c
        }
    }
    return $null
}

function Stop-RunningApp {
    $running = @(Get-Process -Name 'pk-audio-router' -ErrorAction SilentlyContinue)
    if ($running.Count -eq 0) { return }
    $exePath = ($running | Select-Object -ExpandProperty Path -ErrorAction SilentlyContinue | Where-Object { $_ } | Select-Object -First 1)
    if ($exePath -and (Test-Path -LiteralPath $exePath)) {
        Write-Info 'Stopping running PK AUDIO ROUTER instance cleanly...'
        try {
            Start-Process -FilePath $exePath -ArgumentList '--quit' -Wait -ErrorAction SilentlyContinue | Out-Null
        } catch {
            # Ignore and verify below.
        }
    }
    $deadline = (Get-Date).AddSeconds(10)
    while ((Get-Date) -lt $deadline) {
        if (-not (Get-Process -Name 'pk-audio-router' -ErrorAction SilentlyContinue)) { return }
        Start-Sleep -Milliseconds 300
    }
    Get-Process -Name 'pk-audio-router' -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
}

function Find-LocalInstaller {
    $dirs = @(
        $RepoRoot,
        (Join-Path $RepoRoot 'target\release\bundle\nsis'),
        (Join-Path $env:USERPROFILE 'Downloads')
    )
    foreach ($d in $dirs) {
        if (-not (Test-Path -LiteralPath $d)) { continue }
        $match = Get-ChildItem -LiteralPath $d -File -Filter '*_x64-setup.exe' -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -match 'PK[-_ ]?AUDIO[-_ ]?ROUTER' } |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 1
        if ($match) { return $match.FullName }
    }
    return $null
}

function Find-LocalVbCable {
    $setupName = if ([Environment]::Is64BitOperatingSystem) { 'VBCABLE_Setup_x64.exe' } else { 'VBCABLE_Setup.exe' }
    $roots = @($RepoRoot, (Join-Path $env:USERPROFILE 'Downloads'))
    foreach ($r in $roots) {
        if (-not (Test-Path -LiteralPath $r)) { continue }
        $folders = Get-ChildItem -LiteralPath $r -Directory -Filter 'VBCABLE*' -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending
        foreach ($f in $folders) {
            $exe = Join-Path $f.FullName $setupName
            if (Test-Path -LiteralPath $exe) {
                return @{ Type = 'exe'; Path = $exe }
            }
        }
        $zip = Get-ChildItem -LiteralPath $r -File -Filter 'VBCABLE_Driver_Pack*.zip' -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 1
        if ($zip) {
            return @{ Type = 'zip'; Path = $zip.FullName }
        }
    }
    return $null
}

function Download-File([string]$Url, [string]$OutFile) {
    if (-not $Url.StartsWith('https://', [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing non-HTTPS download URL: $Url"
    }
    $headers = @{ 'User-Agent' = 'PKAudioRouter-Setup/1.0' }
    Invoke-WebRequest -UseBasicParsing -Uri $Url -OutFile $OutFile -Headers $headers -TimeoutSec 120
    Unblock-File -LiteralPath $OutFile -ErrorAction SilentlyContinue
}

function Ensure-DesktopShortcut([string]$TargetExe) {
    $desktop = [Environment]::GetFolderPath('Desktop')
    if (-not $desktop -or -not (Test-Path -LiteralPath $desktop)) {
        throw 'Could not locate the Desktop folder.'
    }
    $lnkPath = Join-Path $desktop 'PK AUDIO ROUTER.lnk'
    $ws = New-Object -ComObject WScript.Shell
    $sc = $ws.CreateShortcut($lnkPath)
    $sc.TargetPath = $TargetExe
    $sc.WorkingDirectory = Split-Path -Parent $TargetExe
    $sc.IconLocation = "$TargetExe,0"
    $sc.Description = 'PK AUDIO ROUTER - Play Windows audio on two headphones at once'
    $sc.Save()
    return $lnkPath
}

Write-Host '============================================================' -ForegroundColor Cyan
Write-Host '  PK AUDIO ROUTER - Universal Windows 10/11 Setup' -ForegroundColor Cyan
Write-Host '============================================================' -ForegroundColor Cyan
if ($DryRun) { Write-Info '(DryRun mode: no changes will be made)' }

if ($env:OS -ne 'Windows_NT') {
    throw 'This setup script only runs on Windows 10 or Windows 11.'
}
if (-not [Environment]::Is64BitOperatingSystem) {
    Write-Warn '32-bit Windows detected. Prebuilt PK AUDIO ROUTER releases target 64-bit Windows (x64).'
}

$statusWebView2 = 'Missing'
$statusVbCable  = 'Missing'
$statusApp      = 'Not installed'
$statusShortcut = 'Missing'
$needsReboot    = $false
$installedExe   = $null

# ------------------------------------------------------------------
# Step 1: Microsoft Edge WebView2 Runtime
# ------------------------------------------------------------------
Write-Step '[1/4] Checking Microsoft Edge WebView2 Runtime'
$wv2 = Get-WebView2Version
if ($wv2) {
    Write-Ok "WebView2 Runtime installed (version $wv2)."
    $statusWebView2 = "OK ($wv2)"
} elseif ($DryRun) {
    Write-Info 'Would install Microsoft Edge WebView2 Runtime via winget or Microsoft Evergreen Bootstrapper.'
    $statusWebView2 = 'Would install'
} else {
    Write-Info 'WebView2 Runtime is missing. Installing...'
    $winget = Get-Command winget -ErrorAction SilentlyContinue
    if ($winget) {
        & $winget.Source install --id Microsoft.EdgeWebView2Runtime --exact --silent --accept-package-agreements --accept-source-agreements
    } else {
        $boot = Join-Path $env:TEMP 'MicrosoftEdgeWebview2Setup.exe'
        Download-File -Url $WebView2Url -OutFile $boot
        Start-Process -FilePath $boot -ArgumentList '/silent', '/install' -Wait
        Remove-Item -LiteralPath $boot -Force -ErrorAction SilentlyContinue
    }
    $wv2 = Get-WebView2Version
    if ($wv2) {
        Write-Ok "WebView2 Runtime installed (version $wv2)."
        $statusWebView2 = "Installed ($wv2)"
    } else {
        Write-Warn 'WebView2 Runtime did not register. Install it from https://developer.microsoft.com/microsoft-edge/webview2/'
    }
}

# ------------------------------------------------------------------
# Step 2: VB-CABLE Virtual Audio Driver (separate official installer)
# ------------------------------------------------------------------
Write-Step '[2/4] Checking VB-CABLE virtual audio driver'
$vbState = Get-VbCableState
if ($vbState -eq 'Active') {
    Write-Ok 'VB-CABLE is installed and active.'
    $statusVbCable = 'OK (Active)'
} elseif ($vbState -eq 'Disabled') {
    Write-Ok 'VB-CABLE is installed (currently hidden/disabled; PK AUDIO ROUTER turns it on automatically when needed).'
    $statusVbCable = 'OK (Hidden when off)'
} elseif ($vbState -eq 'NeedsReboot') {
    Write-Warn 'VB-CABLE driver is installed, but audio endpoints are not active yet — restart Windows to finish activation.'
    $statusVbCable = 'Installed (reboot required)'
    $needsReboot = $true
} else {
    Write-Info 'VB-CABLE is donationware by VB-Audio (https://www.vb-cable.com).'
    Write-Info 'Per VB-Audio license terms, it cannot be bundled inside PK AUDIO ROUTER.'
    Write-Info 'This step launches the unmodified official VB-CABLE installer separately (requires Admin / UAC).'
    $setupName = if ([Environment]::Is64BitOperatingSystem) { 'VBCABLE_Setup_x64.exe' } else { 'VBCABLE_Setup.exe' }
    $localVb = Find-LocalVbCable
    if ($DryRun) {
        if ($localVb) {
            Write-Info "Would use local VB-CABLE $($localVb.Type): $($localVb.Path)"
        } else {
            Write-Info "Would download latest official unmodified VB-CABLE package (fallback: $VbCableFallback) and launch $setupName as Admin."
        }
        $statusVbCable = 'Would prompt install'
    } else {
        $vbExe = $null
        $vbTempDir = Join-Path $env:TEMP 'pk-ar-vbcable'
        $downloadedZip = $null
        try {
            if ($localVb -and $localVb.Type -eq 'exe') {
                Write-Info "Found extracted VB-CABLE installer: $($localVb.Path)"
                $vbExe = $localVb.Path
            } else {
                $zipPath = $null
                if ($localVb -and $localVb.Type -eq 'zip') {
                    Write-Info "Found local VB-CABLE archive: $($localVb.Path)"
                    $zipPath = $localVb.Path
                } else {
                    $vbUrl = Get-LatestVbCableUrl
                    $zipPath = Join-Path $env:TEMP 'VBCABLE_Driver_Pack.zip'
                    $downloadedZip = $zipPath
                    Write-Info "Downloading official VB-CABLE package from $vbUrl ..."
                    Download-File -Url $vbUrl -OutFile $zipPath
                }
                Remove-Item -LiteralPath $vbTempDir -Recurse -Force -ErrorAction SilentlyContinue
                Expand-Archive -LiteralPath $zipPath -DestinationPath $vbTempDir -Force
                Get-ChildItem -LiteralPath $vbTempDir -Recurse -File -ErrorAction SilentlyContinue |
                    Unblock-File -ErrorAction SilentlyContinue
                $candidate = Join-Path $vbTempDir $setupName
                if (Test-Path -LiteralPath $candidate) {
                    $vbExe = $candidate
                }
            }
            if ($vbExe) {
                Unblock-File -LiteralPath $vbExe -ErrorAction SilentlyContinue
                Write-Info "Launching $setupName as Administrator."
                Write-Info "-> Approve the UAC prompt, click 'Install Driver', and close VB-CABLE Setup when done."
                Start-Process -FilePath $vbExe -WorkingDirectory (Split-Path -Parent $vbExe) -Verb RunAs -Wait
                Start-Sleep -Seconds 2
                $vbAfter = Get-VbCableState
                if ($vbAfter -eq 'Active') {
                    Write-Ok 'VB-CABLE installed and active!'
                    $statusVbCable = 'Installed (Active)'
                } elseif ($vbAfter -eq 'Disabled') {
                    Write-Ok 'VB-CABLE installed.'
                    $statusVbCable = 'Installed'
                } elseif ($vbAfter -eq 'NeedsReboot') {
                    Write-Warn 'VB-CABLE installed — restart Windows to finish activating CABLE Input / CABLE Output.'
                    $statusVbCable = 'Installed (reboot required)'
                    $needsReboot = $true
                } else {
                    Write-Warn 'VB-CABLE was not detected after setup exited (cancelled or reboot pending).'
                    $statusVbCable = 'Pending / skipped'
                }
            } else {
                Write-Warn "Could not find $setupName. Opening $VbCablePage ..."
                Start-Process $VbCablePage | Out-Null
            }
        } catch {
            Write-Warn "VB-CABLE setup did not complete: $($_.Exception.Message)"
            Write-Info "Install it anytime from $VbCablePage (extract zip, run $setupName as Admin)."
            $statusVbCable = 'Skipped / manual'
        } finally {
            if ($downloadedZip -and (Test-Path -LiteralPath $downloadedZip)) {
                Remove-Item -LiteralPath $downloadedZip -Force -ErrorAction SilentlyContinue
            }
            if (Test-Path -LiteralPath $vbTempDir) {
                Remove-Item -LiteralPath $vbTempDir -Recurse -Force -ErrorAction SilentlyContinue
            }
        }
    }
}

# ------------------------------------------------------------------
# Step 3: PK AUDIO ROUTER
# ------------------------------------------------------------------
Write-Step '[3/4] Installing PK AUDIO ROUTER'
$localInstaller = Find-LocalInstaller
$localPortable  = Join-Path $RepoRoot 'target\release\pk-audio-router.exe'
$existingExe    = Find-InstalledExe
$tauriCargo     = Join-Path $RepoRoot 'app\src-tauri\Cargo.toml'

if ($DryRun) {
    if ($localInstaller) {
        Write-Info "Would run local installer: $localInstaller"
        $statusApp = 'Would install (local setup)'
    } elseif ($existingExe) {
        Write-Info "Already installed at: $existingExe"
        $statusApp = "OK ($existingExe)"
    } elseif (Test-Path -LiteralPath $localPortable) {
        Write-Info "Would install portable copy from: $localPortable"
        $statusApp = 'Would copy portable exe'
    } else {
        Write-Info "Would check latest GitHub Release ($ReleasesApi), or build from source if Rust+Node are available."
        $statusApp = 'Would fetch from GitHub'
    }
    $installedExe = $existingExe
} else {
    $installerToRun = $null
    $dlDir = Join-Path $env:TEMP 'PKAudioRouter-setup'

    if ($localInstaller) {
        Write-Info "Using local installer: $localInstaller"
        $installerToRun = $localInstaller
    } else {
        Write-Info "Checking GitHub Releases for latest installer..."
        try {
            $rel = Invoke-RestMethod -UseBasicParsing -Uri $ReleasesApi -Headers @{
                'User-Agent'           = 'PKAudioRouter-Setup/1.0'
                'Accept'               = 'application/vnd.github+json'
                'X-GitHub-Api-Version' = '2022-11-28'
            } -TimeoutSec 30
            $asset = $rel.assets | Where-Object { $_.name -like '*_x64-setup.exe' } | Select-Object -First 1
            if ($asset) {
                New-Item -ItemType Directory -Force -Path $dlDir | Out-Null
                $safeName = Split-Path -Leaf $asset.name
                $dlPath = Join-Path $dlDir $safeName
                Write-Info "Downloading $safeName ($($rel.tag_name))..."
                Download-File -Url $asset.browser_download_url -OutFile $dlPath
                if ($asset.size -gt 0 -and (Get-Item -LiteralPath $dlPath).Length -ne [int64]$asset.size) {
                    throw "Downloaded size mismatch for $safeName."
                }
                if ($asset.digest -and $asset.digest -match '^sha256:([0-9a-fA-F]{64})$') {
                    $expected = $Matches[1].ToLowerInvariant()
                    $actual = (Get-FileHash -LiteralPath $dlPath -Algorithm SHA256).Hash.ToLowerInvariant()
                    if ($actual -ne $expected) {
                        throw "SHA-256 mismatch for $safeName (expected $expected, got $actual)."
                    }
                    Write-Ok 'Installer SHA-256 verified.'
                }
                $installerToRun = $dlPath
            } else {
                Write-Info 'No x64 installer asset found on the latest release.'
            }
        } catch {
            $httpCode = $null
            if ($_.Exception.Response -and $_.Exception.Response.StatusCode) {
                $httpCode = [int]$_.Exception.Response.StatusCode
            }
            if ($httpCode -eq 404) {
                Write-Info 'No published GitHub release yet; checking local build fallback...'
            } else {
                Write-Warn "Could not fetch a GitHub release: $($_.Exception.Message)"
            }
        }
    }

    # Source-build fallback if no installer and no prebuilt exe exist yet.
    if (-not $installerToRun -and -not (Test-Path -LiteralPath $localPortable) -and (Test-Path -LiteralPath $tauriCargo)) {
        $hasCargo = [bool](Get-Command cargo -ErrorAction SilentlyContinue)
        $hasNpm   = [bool](Get-Command npm -ErrorAction SilentlyContinue)
        if ($hasCargo -and $hasNpm) {
            Write-Info 'No release installer found, but Rust and Node.js are installed. Building from source...'
            Push-Location (Join-Path $RepoRoot 'app')
            try {
                & npm ci
                if ($LASTEXITCODE -ne 0) { throw 'npm ci failed.' }
                & npx tauri build --bundles nsis
                if ($LASTEXITCODE -ne 0) { throw 'tauri build failed.' }
            } finally {
                Pop-Location
            }
            $installerToRun = Find-LocalInstaller
        }
    }

    if ($installerToRun) {
        Stop-RunningApp
        Write-Info 'Running per-user NSIS installer (no admin required)...'
        $proc = Start-Process -FilePath $installerToRun -ArgumentList '/P' -Wait -PassThru
        if ($proc.ExitCode -ne 0) {
            throw "PK AUDIO ROUTER installer failed with exit code $($proc.ExitCode)."
        }
        if (Test-Path -LiteralPath $dlDir) {
            Remove-Item -LiteralPath $dlDir -Recurse -Force -ErrorAction SilentlyContinue
        }
        $installedExe = Find-InstalledExe
        if ($installedExe) {
            Write-Ok "Installed to $installedExe"
            $statusApp = 'Installed (NSIS)'
        } else {
            Write-Warn 'Installer completed, but pk-audio-router.exe was not found in the default folder.'
            $statusApp = 'Installer finished'
        }
    } elseif ($existingExe) {
        Write-Ok "Using existing installation: $existingExe"
        $installedExe = $existingExe
        $statusApp = 'OK (existing)'
    } elseif (Test-Path -LiteralPath $localPortable) {
        Stop-RunningApp
        $destDir = Join-Path $env:LOCALAPPDATA 'Programs\PK AUDIO ROUTER'
        New-Item -ItemType Directory -Force -Path $destDir | Out-Null
        $destExe = Join-Path $destDir 'pk-audio-router.exe'
        Copy-Item -LiteralPath $localPortable -Destination $destExe -Force
        Write-Ok "Installed portable copy to $destExe"
        $installedExe = $destExe
        $statusApp = 'Installed (portable copy)'
    } else {
        Write-Warn 'No published release, local installer, or build toolchain (Rust + Node.js) was found.'
        Write-Info "Download a release from $ReleasesUrl, or install Rust + Node.js and rerun install.bat."
        $statusApp = 'Not available yet'
    }
}

# ------------------------------------------------------------------
# Step 4: Desktop shortcut (on-demand default)
# ------------------------------------------------------------------
Write-Step '[4/4] Setting up Desktop shortcut'
if ($DryRun) {
    $desktop = [Environment]::GetFolderPath('Desktop')
    Write-Info "Would ensure shortcut: $(Join-Path $desktop 'PK AUDIO ROUTER.lnk')"
    $statusShortcut = 'Would create'
} elseif ($installedExe) {
    $lnk = Ensure-DesktopShortcut -TargetExe $installedExe
    Write-Ok "Desktop shortcut ready: $lnk"
    $statusShortcut = "OK ($lnk)"
} else {
    Write-Warn 'Skipped Desktop shortcut because PK AUDIO ROUTER is not installed.'
    $statusShortcut = 'Skipped'
}

# ------------------------------------------------------------------
# Summary
# ------------------------------------------------------------------
Write-Host "`n============================================================" -ForegroundColor Cyan
Write-Host '  Setup Summary' -ForegroundColor Cyan
Write-Host '============================================================' -ForegroundColor Cyan
Write-Host "  WebView2 Runtime : $statusWebView2"
Write-Host "  VB-CABLE Driver  : $statusVbCable"
Write-Host "  PK AUDIO ROUTER  : $statusApp"
Write-Host "  Desktop Shortcut : $statusShortcut"
Write-Host ''
Write-Info 'Defaults: on-demand (stays off until you click Listen Together),'
Write-Info '          Linked volume ON, auto-start & Ctrl+Alt+D hotkey OFF.'
Write-Info 'VB-CABLE credit: https://www.vb-cable.com (donationware).'

if ($needsReboot) {
    Write-Host ''
    Write-Warn 'Please restart Windows so the VB-CABLE audio driver finishes loading,'
    Write-Warn 'then open PK AUDIO ROUTER from your Desktop shortcut.'
} elseif (-not $DryRun -and -not $NoLaunch -and $installedExe) {
    Write-Host ''
    $reply = Read-Host 'Launch PK AUDIO ROUTER now? (Y/n)'
    if ([string]::IsNullOrWhiteSpace($reply) -or $reply -match '^(y|yes)$') {
        Start-Process -FilePath $installedExe
    }
}
