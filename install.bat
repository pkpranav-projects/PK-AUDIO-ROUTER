@echo off
setlocal EnableExtensions
title PK AUDIO ROUTER - Universal Windows Setup
cd /d "%~dp0"

set "SCRIPT=%~dp0scripts\setup.ps1"
set "CLEANUP_SCRIPT="

if not exist "%SCRIPT%" (
    echo Downloading PK AUDIO ROUTER setup helper...
    set "SCRIPT=%TEMP%\pk-audio-router-setup-%RANDOM%.ps1"
    set "CLEANUP_SCRIPT=1"
    powershell -NoProfile -ExecutionPolicy Bypass -Command "[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -UseBasicParsing -Uri 'https://raw.githubusercontent.com/pkpranav-projects/PK-AUDIO-ROUTER/main/scripts/setup.ps1' -OutFile $env:SCRIPT"
    if errorlevel 1 (
        echo.
        echo [ERROR] Could not download setup.ps1. Check your internet connection or clone the repo:
        echo         https://github.com/pkpranav-projects/PK-AUDIO-ROUTER
        if not "%PK_NO_PAUSE%"=="1" pause
        exit /b 1
    )
)

powershell -NoProfile -ExecutionPolicy Bypass -File "%SCRIPT%" %*
set "RC=%ERRORLEVEL%"

if defined CLEANUP_SCRIPT if exist "%SCRIPT%" del /f /q "%SCRIPT%" >nul 2>&1

echo.
if not "%PK_NO_PAUSE%"=="1" pause
exit /b %RC%
