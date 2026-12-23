@echo off
rem Rebuilds PowerMote.exe (standalone, no Python needed on the target PC).
rem Requires Python 3 + internet access on this machine (installs PyInstaller).
setlocal EnableExtensions
title Build PowerMote.exe
cd /d "%~dp0"

python -m pip install --quiet --disable-pip-version-check --upgrade pyinstaller
if errorlevel 1 goto :failed

python -m PyInstaller --noconfirm --clean --onefile --windowed --name PowerMote --distpath "%~dp0_pyi_dist" --workpath "%TEMP%\powermote_pyi_build" --specpath "%TEMP%\powermote_pyi_spec" pc_server.py
if errorlevel 1 goto :failed
if not exist "%~dp0_pyi_dist\PowerMote.exe" goto :failed

copy /y "%~dp0_pyi_dist\PowerMote.exe" "%~dp0PowerMote.exe" >nul
rmdir /s /q "%~dp0_pyi_dist" >nul 2>&1
echo.
echo Built "%~dp0PowerMote.exe" - double-click it or run setup_pc.bat.
echo.
pause
exit /b 0

:failed
echo.
echo Build failed. Make sure Python 3 and PyInstaller can be installed, then try again.
echo.
pause
exit /b 1
