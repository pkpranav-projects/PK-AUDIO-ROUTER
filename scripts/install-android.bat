@echo off
setlocal EnableExtensions
title PK AUDIO ROUTER - Android ADB Setup
cd /d "%~dp0.."

set "APK=%CD%\android\app\build\outputs\apk\debug\app-debug.apk"
if not exist "%APK%" set "APK=%CD%\android\app\build\outputs\apk\release\app-release-unsigned.apk"

set "ADB=adb"
where adb >nul 2>&1
if errorlevel 1 (
    if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" (
        set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
    ) else (
        echo [ERROR] adb not found. Install Android Platform-Tools or open android\ in Android Studio.
        pause
        exit /b 1
    )
)

echo Checking connected Android device...
"%ADB%" devices
echo.
echo [Phase 0] Hardware capability probe (A2DP / LE Audio / strategy routing):
"%ADB%" shell getprop ro.product.manufacturer
"%ADB%" shell getprop ro.product.model
"%ADB%" shell getprop ro.build.version.release
"%ADB%" shell getprop ro.build.version.sdk
"%ADB%" shell dumpsys bluetooth_manager | findstr /i "ActiveDevice A2dpStateMachine MaxConnected LeAudio Broadcast"
echo.

if exist "%APK%" (
    echo Installing %APK% ...
    "%ADB%" install -r "%APK%"
    if errorlevel 1 (
        echo [ERROR] APK install failed. Enable USB Debugging and authorize this PC on your phone.
        pause
        exit /b 1
    )
    echo [OK] Installed PK AUDIO ROUTER!
    echo Launching app...
    "%ADB%" shell monkey -p com.pkpranav.pkaudiorouter -c android.intent.category.LAUNCHER 1 >nul 2>&1
) else (
    echo [INFO] No local APK found at %APK%.
    echo Build it first with: cd android ^&^& gradlew.bat assembleDebug
)

echo.
echo Reminder: For Tier 2 combined routing without root, install Shizuku
echo (https://github.com/RikkaApps/Shizuku) and start it via Wireless Debugging.
pause
