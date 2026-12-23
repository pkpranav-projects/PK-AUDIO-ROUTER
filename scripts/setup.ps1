<#
.SYNOPSIS
    Universal Windows 10/11 setup script for PK AUDIO ROUTER.
    Checks/installs WebView2 Runtime, guides VB-CABLE installation (separate official installer),
    installs PK AUDIO ROUTER (local setup exe, GitHub Release, or local build), and ensures a
    Desktop shortcut exists with default on-demand behavior.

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

$RepoOwner    = 'pkpranav-projects'
$RepoName     = 'PK-AUDIO-ROUTER'
$RepoUrl      = "https://github.com/$RepoOwner/$RepoName"
$ReleasesUrl  = "$RepoUrl/releases/latest"
$ReleasesApi  = "https://api.github.com/repos/$RepoOwner/$RepoName/releases/latest"
$VbCablePage  = 'https://vb-audio.com/Cable/'
$VbCableZip   = 'https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack46.zip'
$WebView2Url  = 'https://go.microsoft.com/fwlink/p/?LinkId=2124703'
$WebView2Guid = '{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}'

$RepoRoot = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path (Join-Path $RepoRoot 'README.md'))) {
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

function Test-VbCableInstalled {
    # Check both AudioEndpoint and MEDIA classes so a disabled/hidden VB-CABLE still counts.
    $media = Get-PnpDevice -Class MEDIA -ErrorAction SilentlyContinue |
        Where-Object { $_.FriendlyName -match 'VB-Audio Virtual Cable' }
    if ($media) { return $true }
    $ep = Get-PnpDevice -Class AudioEndpoint -ErrorAction SilentlyContinue |
        Where-Object { $_.FriendlyName -match 'CABLE (Input|Output)' }
    return [bool]$ep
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
if (Test-VbCableInstalled) {
    Write-Ok 'VB-CABLE is already installed.'
    $statusVbCable = 'OK'
} else {
    Write-Info 'VB-CABLE is donationware by VB-Audio (https://www.vb-cable.com).'
    Write-Info 'Per VB-Audio license terms, this script launches the unmodified official VB-CABLE installer separately.'
    $setupName = if ([Environment]::Is64BitOperatingSystem) { 'VBCABLE_Setup_x64.exe' } else { 'VBCABLE_Setup.exe' }
    $localVb = Find-LocalVbCable
    if ($DryRun) {
        if ($localVb) {
            Write-Info "Would use local VB-CABLE $($localVb.Type): $($localVb.Path)"
        } else {
            Write-Info "Would download unmodified $VbCableZip and launch $setupName as Administrator."
        }
        $statusVbCable = 'Would prompt install'
    } else {
        $vbExe = $null
        $vbTempDir = Join-Path $env:TEMP 'pk-ar-vbcable'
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
                    $zipPath = Join-Path $env:TEMP 'VBCABLE_Driver_Pack46.zip'
                    Write-Info "Downloading official VB-CABLE package from $VbCableZip ..."
                    Download-File -Url $VbCableZip -OutFile $zipPath
                }
                Remove-Item -LiteralPath $vbTempDir -Recurse -Force -ErrorAction SilentlyContinue
                Expand-Archive -LiteralPath $zipPath -DestinationPath $vbTempDir -Force
                $candidate = Join-Path $vbTempDir $setupName
                if (Test-Path -LiteralPath $candidate) {
                    $vbExe = $candidate
                }
            }
            if ($vbExe) {
                Write-Info "Launching $setupName as Administrator. Click 'Install Driver' in the VB-CABLE window."
                Start-Process -FilePath $vbExe -WorkingDirectory (Split-Path -Parent $vbExe) -Verb RunAs -Wait
                Start-Sleep -Seconds 2
                if (Test-VbCableInstalled) {
                    Write-Ok 'VB-CABLE detected. Restart Windows if VB-CABLE prompted you to reboot.'
                    $statusVbCable = 'Installed (reboot if prompted)'
                    $needsReboot = $true
                } else {
                    Write-Warn 'VB-CABLE was not detected yet. Restart Windows after installing, or run it manually.'
                    $statusVbCable = 'Pending / skipped'
                }
            } else {
                Write-Warn "Could not find $setupName. Opening $VbCablePage ..."
                Start-Process $VbCablePage | Out-Null
            }
        } catch {
            Write-Warn "VB-CABLE setup did not complete: $($_.Exception.Message)"
            Write-Info "You can install VB-CABLE manually anytime from $VbCablePage"
            $statusVbCable = 'Skipped / manual'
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
        Write-Info "Would check latest release at: $ReleasesApi"
        $statusApp = 'Would fetch from GitHub'
    }
    $installedExe = $existingExe
} else {
    $installerToRun = $null
    if ($localInstaller) {
        Write-Info "Using local installer: $localInstaller"
        $installerToRun = $localInstaller
    } else {
        Write-Info "Checking GitHub Releases for latest installer ($ReleasesApi)..."
        try {
            $rel = Invoke-RestMethod -UseBasicParsing -Uri $ReleasesApi -Headers @{
                'User-Agent'           = 'PKAudioRouter-Setup/1.0'
                'Accept'               = 'application/vnd.github+json'
                'X-GitHub-Api-Version' = '2022-11-28'
            } -TimeoutSec 30
            $asset = $rel.assets | Where-Object { $_.name -like '*_x64-setup.exe' } | Select-Object -First 1
            if ($asset) {
                $dlDir = Join-Path $env:TEMP 'PKAudioRouter-setup'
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
                Write-Info 'No x64 installer asset found on the latest release yet.'
            }
        } catch {
            Write-Warn "Could not fetch a GitHub release: $($_.Exception.Message)"
        }
    }

    if ($installerToRun) {
        Write-Info 'Running per-user NSIS installer (no admin required)...'
        $proc = Start-Process -FilePath $installerToRun -ArgumentList '/P' -Wait -PassThru
        if ($proc.ExitCode -ne 0) {
            throw "PK AUDIO ROUTER installer failed with exit code $($proc.ExitCode)."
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
        $destDir = Join-Path $env:LOCALAPPDATA 'Programs\PK AUDIO ROUTER'
        New-Item -ItemType Directory -Force -Path $destDir | Out-Null
        $destExe = Join-Path $destDir 'pk-audio-router.exe'
        Copy-Item -LiteralPath $localPortable -Destination $destExe -Force
        Write-Ok "Installed portable copy to $destExe"
        $installedExe = $destExe
        $statusApp = 'Installed (portable copy)'
    } else {
        Write-Warn "No published release or local installer was found yet."
        Write-Info "Check $ReleasesUrl, or build from source with Rust + Node.js:"
        Write-Info '  cd app && npm ci && npx tauri build'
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
