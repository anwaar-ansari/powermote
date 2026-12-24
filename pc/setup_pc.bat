@echo off
rem PowerMote PC setup: runs the server hidden at every login and opens the firewall.
rem   setup_pc.bat              install autostart + firewall, start the server now
rem   setup_pc.bat tailscale    allow the app to reach this PC over Tailscale
rem   setup_pc.bat status       show what is installed
rem   setup_pc.bat uninstall    remove autostart + firewall rules
setlocal EnableExtensions
title PowerMote setup
cd /d "%~dp0"

set "SCRIPT=%~dp0pc_server.py"
set "EXE=%~dp0PowerMote.exe"
set "LOG_FILE=%~dp0pc_server.log"
set "RUN_KEY=HKCU\Software\Microsoft\Windows\CurrentVersion\Run"
set "RUN_NAME=PowerMote"
set "FW_RULE=PowerMote"
set "FW_DISC_RULE=PowerMote Discovery"
set "FW_VPN_RULE=PowerMote Tailscale"
set "PORT=8765"
set "DISCOVERY_PORT=8766"
set "MODE=%~1"
if not defined MODE set "MODE=install"

if /i "%MODE%"=="firewall-install" goto :fw_install_only
if /i "%MODE%"=="firewall-uninstall" goto :fw_uninstall_only
if /i "%MODE%"=="tailscale-firewall" goto :fw_tailscale_only
if /i "%MODE%"=="tailscale" goto :tailscale
if /i "%MODE%"=="status" goto :status
if /i "%MODE%"=="uninstall" goto :uninstall
if /i "%MODE%"=="install" goto :install

echo Usage: setup_pc.bat [install ^| tailscale ^| uninstall ^| status]
exit /b 2

rem ---------------------------------------------------------------------------
rem install
rem ---------------------------------------------------------------------------
:install
if exist "%EXE%" goto :install_runtime_ready
call :find_python
if errorlevel 1 goto :no_python
:install_runtime_ready

call :install_autostart
if errorlevel 1 goto :autostart_failed
echo [OK] Autostart at login registered for this Windows user.

call :ensure_firewall
if errorlevel 1 echo [!] Firewall rules are missing. If the phone cannot connect, run setup_pc.bat as administrator.

call :start_hidden
echo.
echo PowerMote is installed and running in the background.
echo   Status page : http://127.0.0.1:%PORT%/   [PC address, token, pairing code]
echo   Log file    : %LOG_FILE%
echo   Undo with   : setup_pc.bat uninstall
echo.
pause
exit /b 0

:no_python
echo Python 3 was not found on this PC.
echo Install it from https://www.python.org/downloads/ and tick "Add python.exe to PATH".
echo.
pause
exit /b 1

:autostart_failed
echo Could not write the autostart entry in the registry.
echo.
pause
exit /b 1

rem ---------------------------------------------------------------------------
rem status
rem ---------------------------------------------------------------------------
:status
if exist "%EXE%" echo Runtime       : PowerMote.exe [bundled, no Python needed]
call :find_python
if errorlevel 1 (
    echo Python        : not found
) else (
    echo Python        : %PY_CMD%
    echo Python window : %PYW_CMD%
)
call :is_admin
if errorlevel 1 (echo Administrator : no) else (echo Administrator : yes)
reg query "%RUN_KEY%" /v "%RUN_NAME%" >nul 2>&1
if errorlevel 1 (echo Autostart     : not installed) else (echo Autostart     : installed)
call :rule_exists "%FW_RULE%"
if errorlevel 1 (echo Firewall TCP  : rule not found) else (echo Firewall TCP  : rule present)
call :rule_exists "%FW_DISC_RULE%"
if errorlevel 1 (echo Firewall UDP  : rule not found) else (echo Firewall UDP  : rule present)
call :rule_exists "%FW_VPN_RULE%"
if errorlevel 1 (echo Firewall VPN  : rule not found) else (echo Firewall VPN  : rule present)
exit /b 0

rem ---------------------------------------------------------------------------
rem tailscale
rem ---------------------------------------------------------------------------
:tailscale
call :ensure_vpn_rule
if errorlevel 1 goto :vpn_failed
where tailscale >nul 2>&1
if errorlevel 1 goto :no_tailscale_cli
echo Tailscale address[es] of this PC:
tailscale ip -4
goto :tailscale_help
:no_tailscale_cli
echo Tailscale CLI was not found on PATH. Install it from https://tailscale.com/download
:tailscale_help
echo.
echo In the PowerMote app: PC settings - enter the 100.x address above, port 8765 and your token.
echo For HTTPS with a real certificate, run:  tailscale serve --bg %PORT%
echo then use host [your-pc].[your-tailnet].ts.net, port 443, switch "Use HTTPS" on.
echo.
pause
exit /b 0

:vpn_failed
echo [!] The Tailscale firewall rule was not added. Approve the administrator prompt,
echo     or run setup_pc.bat tailscale from an elevated terminal.
echo.
pause
exit /b 1

rem ---------------------------------------------------------------------------
rem uninstall
rem ---------------------------------------------------------------------------
:uninstall
reg delete "%RUN_KEY%" /v "%RUN_NAME%" /f >nul 2>&1
if not errorlevel 1 echo [OK] Autostart entry removed.
if errorlevel 1 echo [ ] No autostart entry was present.

set "HAVE_FW="
call :rule_exists "%FW_RULE%"
if not errorlevel 1 set "HAVE_FW=1"
call :rule_exists "%FW_DISC_RULE%"
if not errorlevel 1 set "HAVE_FW=1"
call :rule_exists "%FW_VPN_RULE%"
if not errorlevel 1 set "HAVE_FW=1"
if not defined HAVE_FW goto :fw_done

call :is_admin
if errorlevel 1 (
    echo A Windows prompt will ask for administrator approval to remove the firewall rules...
    powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -ArgumentList 'firewall-uninstall' -Verb RunAs -Wait -WindowStyle Hidden" >nul 2>&1
) else (
    call :firewall_remove_inline
)
:fw_done
rem Also remove the optional boot-time lock-screen task when this runs elevated.
schtasks /Delete /TN "PowerMote" /F >nul 2>&1
echo [OK] Firewall rules are gone.
echo.
echo The background server keeps running until you sign out or end PowerMote.exe / pythonw.exe in Task Manager.
echo If the lock-screen boot task was installed, remove it with: setup_lock_screen.bat remove
echo.
pause
exit /b 0

rem ---------------------------------------------------------------------------
rem helpers
rem ---------------------------------------------------------------------------
:find_python
set "PY_EXE="
set "PYTHONW_EXE="
set "PY_CMD="
set "PYW_CMD="
for /f "delims=" %%I in ('where python 2^>nul') do call :try_python "%%I"
if defined PY_CMD goto :find_python_done
where py >nul 2>&1
if errorlevel 1 exit /b 1
py -3 -c "import sys; sys.exit(0 if sys.version_info[0] == 3 else 1)" >nul 2>&1
if errorlevel 1 exit /b 1
set "PY_CMD=py -3"
set "PYW_CMD=py -3"
where pyw >nul 2>&1
if not errorlevel 1 set "PYW_CMD=pyw -3"
:find_python_done
if not defined PYW_CMD set "PYW_CMD=%PY_CMD%"
exit /b 0

:try_python
if defined PY_CMD exit /b 0
"%~1" -c "import sys; sys.exit(0 if sys.version_info[0] == 3 else 1)" >nul 2>&1
if errorlevel 1 exit /b 0
set "PY_EXE=%~1"
set "PY_CMD="%~1""
set "PYW_CMD="%~1""
if exist "%~dp1pythonw.exe" set "PYTHONW_EXE=%~dp1pythonw.exe"
if exist "%~dp1pythonw.exe" set "PYW_CMD="%~dp1pythonw.exe""
exit /b 0

:install_autostart
if exist "%EXE%" goto :autostart_binary
if defined PYTHONW_EXE goto :autostart_exe
reg add "%RUN_KEY%" /v "%RUN_NAME%" /t REG_SZ /d "%PYW_CMD% \"%SCRIPT%\" --quiet" /f >nul 2>&1
exit /b %errorlevel%

:autostart_binary
reg add "%RUN_KEY%" /v "%RUN_NAME%" /t REG_SZ /d "\"%EXE%\" --quiet --tray" /f >nul 2>&1
exit /b %errorlevel%

:autostart_exe
reg add "%RUN_KEY%" /v "%RUN_NAME%" /t REG_SZ /d "\"%PYTHONW_EXE%\" \"%SCRIPT%\" --quiet" /f >nul 2>&1
exit /b %errorlevel%

:start_hidden
if exist "%EXE%" goto :start_hidden_binary
if defined PYTHONW_EXE goto :start_hidden_exe
set "PM_SCRIPT=%SCRIPT%"
powershell -NoProfile -Command "Start-Process -FilePath 'pyw' -ArgumentList @('-3',$env:PM_SCRIPT,'--quiet') -WindowStyle Hidden -ErrorAction SilentlyContinue; if (-not $?) { Start-Process -FilePath 'py' -ArgumentList @('-3',$env:PM_SCRIPT,'--quiet') -WindowStyle Hidden }" >nul 2>&1
exit /b 0

:start_hidden_exe
set "PM_PYW=%PYTHONW_EXE%"
set "PM_SCRIPT=%SCRIPT%"
powershell -NoProfile -Command "Start-Process -FilePath $env:PM_PYW -ArgumentList @($env:PM_SCRIPT,'--quiet') -WindowStyle Hidden" >nul 2>&1
exit /b 0

:start_hidden_binary
set "PM_EXE=%EXE%"
powershell -NoProfile -Command "Start-Process -FilePath $env:PM_EXE -ArgumentList @('--quiet','--tray') -WindowStyle Hidden" >nul 2>&1
exit /b 0

:is_admin
net session >nul 2>&1
exit /b %errorlevel%

:rule_exists
netsh advfirewall firewall show rule name="%~1" 2>nul | findstr /i /c:"Rule Name" >nul
exit /b %errorlevel%

:ensure_firewall
call :rule_exists "%FW_RULE%"
if errorlevel 1 goto :need_firewall
call :rule_exists "%FW_DISC_RULE%"
if errorlevel 1 goto :need_firewall
echo [OK] Windows Firewall rules are already present.
exit /b 0

:need_firewall
call :is_admin
if errorlevel 1 goto :elevate_firewall_add
call :firewall_install_inline
goto :verify_firewall

:elevate_firewall_add
echo A Windows prompt will ask for administrator approval to allow PowerMote through the firewall...
powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -ArgumentList 'firewall-install' -Verb RunAs -Wait -WindowStyle Hidden" >nul 2>&1

:verify_firewall
call :rule_exists "%FW_RULE%"
if errorlevel 1 exit /b 1
call :rule_exists "%FW_DISC_RULE%"
if errorlevel 1 exit /b 1
echo [OK] Windows Firewall allows PowerMote on private networks: TCP %PORT%, UDP %DISCOVERY_PORT%.
exit /b 0

:firewall_install_inline
netsh advfirewall firewall add rule name="%FW_RULE%" dir=in action=allow protocol=TCP localport=%PORT% profile=private >nul 2>&1
netsh advfirewall firewall add rule name="%FW_DISC_RULE%" dir=in action=allow protocol=UDP localport=%DISCOVERY_PORT% profile=private >nul 2>&1
exit /b 0

:firewall_remove_inline
netsh advfirewall firewall delete rule name="%FW_RULE%" >nul 2>&1
netsh advfirewall firewall delete rule name="%FW_DISC_RULE%" >nul 2>&1
netsh advfirewall firewall delete rule name="%FW_VPN_RULE%" >nul 2>&1
schtasks /Delete /TN "PowerMote" /F >nul 2>&1
exit /b 0

:ensure_vpn_rule
call :rule_exists "%FW_VPN_RULE%"
if not errorlevel 1 (
    echo [OK] Tailscale firewall rule is already present.
    exit /b 0
)
call :is_admin
if errorlevel 1 (
    echo A Windows prompt will ask for administrator approval to allow PowerMote over Tailscale...
    powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -ArgumentList 'tailscale-firewall' -Verb RunAs -Wait -WindowStyle Hidden" >nul 2>&1
) else (
    call :vpn_install_inline
)
call :rule_exists "%FW_VPN_RULE%"
exit /b %errorlevel%

:vpn_install_inline
netsh advfirewall firewall add rule name="%FW_VPN_RULE%" dir=in action=allow protocol=TCP localport=%PORT% profile=any >nul 2>&1
exit /b 0

:fw_tailscale_only
call :vpn_install_inline
exit /b 0

:fw_install_only
call :firewall_install_inline
exit /b 0

:fw_uninstall_only
call :firewall_remove_inline
exit /b 0
