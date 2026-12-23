@echo off
rem Installs (or removes) the boot task that keeps PowerMote reachable at the lock / sign-in screen.
rem   setup_lock_screen.bat            install (asks for administrator approval once)
rem   setup_lock_screen.bat remove     remove the task
setlocal
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup_lock_screen.ps1" %*
echo.
pause
