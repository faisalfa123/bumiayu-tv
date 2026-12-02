@echo off
setlocal
title Bumiayu TV v3.0.0 - Toolkit Installer & Debloater
cd /d "%~dp0"

if exist "%~dp0bin\bumiayu-setup.exe" (
    "%~dp0bin\bumiayu-setup.exe"
) else (
    echo [ERROR] bumiayu-setup.exe tidak ditemukan di folder bin\
    pause
)
pause
