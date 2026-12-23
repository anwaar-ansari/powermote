@echo off
title PowerMote PC server
cd /d "%~dp0"

set "PY=python"
where python >nul 2>nul
if errorlevel 1 (
    where py >nul 2>nul
    if errorlevel 1 (
        echo Python 3 was not found on this PC.
        echo Install it from https://www.python.org/downloads/ and tick "Add python.exe to PATH".
        echo.
        pause
        exit /b 1
    )
    set "PY=py -3"
)

%PY% pc_server.py %*
echo.
pause
