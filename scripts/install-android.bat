@echo off
setlocal EnableExtensions
title PK AUDIO ROUTER - Android Setup
cd /d "%~dp0.."

set "DRY_RUN=0"
set "SHIZUKU_MODE=ask"
set "NO_PAUSE=0"

:parse_args
if "%~1"=="" goto args_done
if /i "%~1"=="--dry-run" set "DRY_RUN=1"
if /i "%~1"=="--with-shizuku" set "SHIZUKU_MODE=yes"
if /i "%~1"=="--normal" set "SHIZUKU_MODE=no"
if /i "%~1"=="--no-pause" set "NO_PAUSE=1"
shift
goto parse_args
:args_done

set "APP_PKG=com.pkpranav.pkaudiorouter"
set "SHIZUKU_PKG=moe.shizuku.privileged.api"
set "SHIZUKU_START=/sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
set "APK=%CD%\android\app\build\outputs\apk\debug\app-debug.apk"
if not exist "%APK%" set "APK=%CD%\android\app\build\outputs\apk\release\app-release-unsigned.apk"

set "ADB=adb"
where adb >nul 2>&1
if errorlevel 1 (
    if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" (
        set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
    ) else (
        if "%DRY_RUN%"=="1" (
            echo [DRY-RUN] adb not found locally; real run would require Android Platform-Tools.
        ) else (
            echo [ERROR] adb not found. Install Android Platform-Tools or open android\ in Android Studio.
            call :maybe_pause
            exit /b 1
        )
    )
)

echo ==============================================
echo   PK AUDIO ROUTER - Android One-Click Setup
echo ==============================================
echo.

if "%DRY_RUN%"=="1" (
    echo [DRY-RUN] ADB: %ADB%
    echo [DRY-RUN] APK: %APK%
    echo [DRY-RUN] Shizuku mode: %SHIZUKU_MODE%
    echo [DRY-RUN] Steps:
    echo   1. Check authorized Android device ^(adb get-state^)
    echo   2. Probe Bluetooth A2DP / LE Audio capabilities
    echo   3. Build APK if missing ^(android\gradlew.bat assembleDebug^)
    echo   4. Install APK and pre-grant runtime permissions ^(adb install -r -g^)
    echo   5. Ensure BLUETOOTH_CONNECT and POST_NOTIFICATIONS are granted
    echo   6. Optionally install official Shizuku APK ^(RikkaApps/Shizuku^) and start via start.sh
    echo   7. Launch PK AUDIO ROUTER
    exit /b 0
)

echo [1/5] Checking connected Android device...
"%ADB%" devices
for /f "delims=" %%S in ('"%ADB%" get-state 2^>nul') do set "ADB_STATE=%%S"
if /i not "%ADB_STATE%"=="device" (
    echo.
    echo [ERROR] No authorized Android device detected.
    echo Enable Developer Options ^> USB Debugging on your phone, plug it in via USB,
    echo and tap Allow on the "Allow USB debugging?" prompt.
    call :maybe_pause
    exit /b 1
)

echo.
echo [2/5] Hardware capability probe ^(A2DP / LE Audio^):
"%ADB%" shell getprop ro.product.manufacturer
"%ADB%" shell getprop ro.product.model
"%ADB%" shell getprop ro.build.version.release
"%ADB%" shell getprop ro.build.version.sdk
"%ADB%" shell dumpsys bluetooth_manager | findstr /i "ActiveDevice A2dpStateMachine MaxConnected LeAudio Broadcast"
echo.

if not exist "%APK%" (
    echo [INFO] No local APK found. Building from source...
    pushd "%CD%\android"
    call gradlew.bat assembleDebug
    if errorlevel 1 (
        popd
        echo [ERROR] Gradle build failed.
        call :maybe_pause
        exit /b 1
    )
    popd
    set "APK=%CD%\android\app\build\outputs\apk\debug\app-debug.apk"
)

echo [3/5] Installing PK AUDIO ROUTER and pre-granting permissions...
"%ADB%" install -r -g "%APK%"
if errorlevel 1 (
    echo [ERROR] APK install failed.
    call :maybe_pause
    exit /b 1
)
"%ADB%" shell pm grant %APP_PKG% android.permission.BLUETOOTH_CONNECT >nul 2>&1
"%ADB%" shell pm grant %APP_PKG% android.permission.POST_NOTIFICATIONS >nul 2>&1
echo [OK] Installed and granted Bluetooth + notification permissions automatically.
echo.

echo [4/5] Shizuku setup ^(only needed for Shizuku Way if Normal Way plays 1 earphone^):
if /i "%SHIZUKU_MODE%"=="ask" (
    set "ANS=Y"
    set /p "ANS=Install/start Shizuku now so both modes are ready? [Y/n]: "
    if /i "%ANS%"=="N" (
        set "SHIZUKU_MODE=no"
    ) else (
        set "SHIZUKU_MODE=yes"
    )
)

if /i "%SHIZUKU_MODE%"=="yes" (
    call :setup_shizuku
) else (
    echo [SKIP] Skipping Shizuku setup. You can still use Normal Way or re-run with --with-shizuku.
)

echo.
echo [5/5] Launching PK AUDIO ROUTER...
"%ADB%" shell monkey -p %APP_PKG% -c android.intent.category.LAUNCHER 1 >nul 2>&1

echo.
echo ==============================================
echo   Done! Open PK AUDIO ROUTER on your phone:
echo   - Choose "Normal Way" first (built-in audio sharing), OR
echo   - Choose "Shizuku Way" and tap "Connect 2 Devices".
echo.
echo   Android security note:
echo   - If you use Shizuku Way, tap "Allow" once on Shizuku's popup.
echo   - Android stops Shizuku on reboot; re-run this script or start it
echo     inside Shizuku via Wireless Debugging after rebooting.
echo ==============================================
call :maybe_pause
exit /b 0

:setup_shizuku
set "SHIZUKU_INSTALLED="
for /f "delims=" %%P in ('"%ADB%" shell pm path %SHIZUKU_PKG% 2^>nul') do set "SHIZUKU_INSTALLED=%%P"

if "%SHIZUKU_INSTALLED%"=="" (
    call :download_and_install_shizuku
) else (
    echo [OK] Shizuku is already installed.
)

set "SHIZUKU_INSTALLED="
for /f "delims=" %%P in ('"%ADB%" shell pm path %SHIZUKU_PKG% 2^>nul') do set "SHIZUKU_INSTALLED=%%P"
if "%SHIZUKU_INSTALLED%"=="" exit /b 0

call :check_shizuku_start
if "%HAS_START_SH%"=="1" (
    echo Starting Shizuku via ADB ^(start.sh^)...
    "%ADB%" shell sh %SHIZUKU_START%
    if errorlevel 1 (
        echo [WARN] start.sh exited non-zero. Trying libshizuku.so fallback...
        call :start_shizuku_lib
    ) else (
        echo [OK] Shizuku started!
    )
) else (
    echo start.sh not found yet; starting Shizuku directly via libshizuku.so...
    call :start_shizuku_lib
)
exit /b 0

:start_shizuku_lib
"%ADB%" shell "pm_path=$(pm path %SHIZUKU_PKG% | head -n 1); apk_path=${pm_path#package:}; lib=$(ls \"$(dirname \"$apk_path\")\"/lib/*/libshizuku.so 2>/dev/null | head -n 1); if [ -n \"$lib\" ]; then \"$lib\"; else exit 1; fi"
if errorlevel 1 (
    echo [INFO] Could not start Shizuku automatically. Open Shizuku on your phone
    echo        and tap Start via Wireless Debugging.
) else (
    echo [OK] Shizuku started!
)
exit /b 0

:download_and_install_shizuku
echo Downloading official latest Shizuku APK from github.com/RikkaApps/Shizuku...
set "SHIZUKU_APK=%TEMP%\pk-shizuku-latest.apk"
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
    "$ErrorActionPreference='Stop';" ^
    "$rel = Invoke-RestMethod -Uri 'https://api.github.com/repos/RikkaApps/Shizuku/releases/latest' -Headers @{'User-Agent'='PKAudioRouter-Installer'};" ^
    "$asset = $rel.assets | Where-Object { $_.name -like '*.apk' } | Select-Object -First 1;" ^
    "if (-not $asset) { throw 'No APK asset found in Shizuku latest release.' };" ^
    "Write-Host ('  Fetching ' + $asset.name + ' (' + $rel.tag_name + ')');" ^
    "Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $env:SHIZUKU_APK -UseBasicParsing"
if errorlevel 1 (
    del /f /q "%SHIZUKU_APK%" >nul 2>&1
    echo [WARN] Could not download Shizuku automatically. Install it manually from https://github.com/RikkaApps/Shizuku/releases/latest
    exit /b 0
)
echo Installing Shizuku...
"%ADB%" install -r "%SHIZUKU_APK%"
set "SHIZUKU_RC=%ERRORLEVEL%"
del /f /q "%SHIZUKU_APK%" >nul 2>&1
if not "%SHIZUKU_RC%"=="0" (
    echo [WARN] Shizuku install failed. Install it manually from https://github.com/RikkaApps/Shizuku/releases/latest
    exit /b 0
)
echo [OK] Shizuku installed.
exit /b 0

:check_shizuku_start
set "HAS_START_SH=0"
for /f "delims=" %%F in ('"%ADB%" shell "if [ -f %SHIZUKU_START% ]; then echo YES; fi" 2^>nul') do (
    if /i "%%F"=="YES" set "HAS_START_SH=1"
)
exit /b 0

:maybe_pause
if "%NO_PAUSE%"=="0" pause
exit /b 0
