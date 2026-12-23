param(
    [switch]$Remove,
    [switch]$Elevated
)
# Registers (or removes) the Windows Scheduled Task "PowerMote" that runs
#   PowerMote.exe --supervisor
# as SYSTEM at boot, so the PC is reachable at the lock / sign-in screen.
$ErrorActionPreference = 'Stop'

function Test-IsAdmin {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object Security.Principal.WindowsPrincipal($identity)
    return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

if (-not (Test-IsAdmin)) {
    $argList = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', ('"' + $PSCommandPath + '"'), '-Elevated')
    if ($Remove) { $argList += '-Remove' }
    try {
        $proc = Start-Process -FilePath 'powershell.exe' -Verb RunAs -ArgumentList $argList -PassThru
        $proc.WaitForExit()
        exit $proc.ExitCode
    } catch {
        Write-Host 'Administrator approval was cancelled or unavailable.'
        exit 1
    }
}

$exe = Join-Path $PSScriptRoot 'PowerMote.exe'
$marker = Join-Path $PSScriptRoot 'lock_screen_result.txt'
$taskName = 'PowerMote'

if ($Remove) {
    try { Stop-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue } catch { }
    Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction SilentlyContinue
    "removed $(Get-Date -Format o)" | Set-Content -Path $marker -Encoding ASCII
    Write-Host '[OK] Boot task "PowerMote" removed. The server now starts at Windows login only.'
    exit 0
}

if (-not (Test-Path -LiteralPath $exe)) {
    Write-Host "PowerMote.exe was not found next to this script: $exe"
    exit 1
}

$action = New-ScheduledTaskAction -Execute $exe -Argument '--supervisor'
$trigger = New-ScheduledTaskTrigger -AtStartup
$principal = New-ScheduledTaskPrincipal -UserId 'NT AUTHORITY\SYSTEM' -LogonType ServiceAccount -RunLevel Highest
$settings = New-ScheduledTaskSettingsSet `
    -AllowStartIfOnBatteries `
    -DontStopIfGoingOnBatteries `
    -ExecutionTimeLimit ([TimeSpan]::Zero) `
    -RestartCount 3 `
    -RestartInterval (New-TimeSpan -Minutes 1) `
    -StartWhenAvailable

Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings `
    -Description 'PowerMote boot-time supervisor: keeps the server reachable at the lock / sign-in screen' -Force | Out-Null
Start-ScheduledTask -TaskName $taskName
"installed $(Get-Date -Format o)" | Set-Content -Path $marker -Encoding ASCII

Write-Host '[OK] Boot task "PowerMote" installed and started.'
Write-Host '     Lock / sign-in screen: boot server runs as SYSTEM (Sleep, Hibernate, Shut down, Restart, timers, schedules, file drop, stats).'
Write-Host '     At Windows login the tray app takes the port over automatically with full desktop features (Lock, Send to PC, custom buttons).'
exit 0
