<#
PowerShell demo recording script for queuectl

Usage:
  - Start your screen recorder.
  - Run this script in PowerShell (run as regular user):
      powershell -ExecutionPolicy Bypass -File .\scripts\demo_recording.ps1

The script performs a guided demo showing enqueue, scheduled jobs, priority,
timeouts, retries/backoff, DLQ, per-job logs, metrics and dashboard.
It starts the dashboard and a worker in the background, enqueues demo jobs,
pauses between steps so the output is visible while recording, and then
cleans up.
#>

param(
    [int]$PauseShort = 3,
    [int]$PauseLong = 10,
    [switch]$SaveLogsToRepo = $true,
    [switch]$Quiet = $false
)

# If set, the script will skip the final Read-Host pause and auto-close (useful for automated smoke tests)
[switch]$AutoClose = $false

Set-StrictMode -Version Latest

function Find-Jar {
    $jars = Get-ChildItem -Path "target" -Filter "queuectl-*.jar" -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending
    if ($jars -and $jars.Length -gt 0) { return $jars[0].FullName }
    return $null
}

# Build if needed
$jar = Find-Jar
if (-not $jar) {
    if (-not $Quiet) { Write-Host "Jar not found. Building..." -ForegroundColor Yellow }
    mvn -DskipTests package
    $jar = Find-Jar
    if (-not $jar) { throw "Failed to build jar" }
}
if (-not $Quiet) { Write-Host "Using jar: $jar" -ForegroundColor Green }

# Clean DB and logs for a fresh demo
if (Test-Path -Path "queuectl.db") {
    try {
        Remove-Item -Path "queuectl.db" -Force -ErrorAction Stop
    } catch {
        Write-Host "Warning: could not remove queuectl.db (it may be in use): $_" -ForegroundColor Yellow
    }
}
if ($SaveLogsToRepo) {
    if (Test-Path -Path "logs") {
        try {
            Remove-Item -Path "logs" -Recurse -Force -ErrorAction Stop
        } catch {
            Write-Host "Warning: could not remove existing logs directory: $_" -ForegroundColor Yellow
        }
    }
    New-Item -ItemType Directory -Path logs -Force | Out-Null
}

# Start dashboard and worker in background, redirect output to files
$timestamp = (Get-Date).ToString('yyyyMMdd_HHmmss')
if ($SaveLogsToRepo) {
    $dashboardLog = Join-Path (Get-Location) "logs\ci_dashboard_$timestamp.log"
    $dashboardErr = Join-Path (Get-Location) "logs\ci_dashboard_${timestamp}.err"
    $workerLog = Join-Path (Get-Location) "logs\ci_worker_$timestamp.log"
    $workerErr = Join-Path (Get-Location) "logs\ci_worker_${timestamp}.err"
} else {
    $dashboardLog = Join-Path $env:TEMP "queuectl_dashboard_$timestamp.log"
    $dashboardErr = Join-Path $env:TEMP "queuectl_dashboard_${timestamp}.err"
    $workerLog = Join-Path $env:TEMP "queuectl_worker_$timestamp.log"
    $workerErr = Join-Path $env:TEMP "queuectl_worker_${timestamp}.err"
}

if (-not $Quiet) { Write-Host "Starting dashboard in a new visible PowerShell window (foreground)..." -ForegroundColor Cyan }
$pwdPath = (Get-Location).Path
$windowTitle = "queuectl-dashboard-$timestamp"
# Command executed inside new PowerShell window: set working dir, set console title, then run the dashboard
$dashCmd = "Set-Location -Path '$pwdPath'; [Console]::Title = '$windowTitle'; java -jar '$jar' dashboard"
# Start a visible PowerShell window with the working directory set so recording captures the console easily
$dashProc = Start-Process -FilePath 'powershell' -ArgumentList '-NoProfile','-NoExit','-ExecutionPolicy','Bypass','-Command',$dashCmd -WorkingDirectory $pwdPath -WindowStyle Normal -PassThru
Start-Sleep -Seconds 2

if (-not $Quiet) { Write-Host "Starting worker (background)..." -ForegroundColor Cyan }
$workerArgs = @('-jar', $jar, 'worker', 'run', '--count', '1')
# Use separate stdout/stderr files for worker too
$workerProcInfo = "Worker stdout: $workerLog ; stderr: $workerErr"
Write-Host $workerProcInfo
$workerProc = Start-Process -FilePath 'java' -ArgumentList $workerArgs -RedirectStandardOutput $workerLog -RedirectStandardError $workerErr -PassThru
Start-Sleep -Seconds 2

# Helper to run CLI commands via the jar
function Run-Cli {
    param([string[]]$Args)
    $cmd = @('java', '-jar', $jar) + $Args
    if (-not $Quiet) { Write-Host "\n> $($cmd -join ' ')" -ForegroundColor Gray }
    $tmpOut = [System.IO.Path]::GetTempFileName()
    $tmpErr = [System.IO.Path]::GetTempFileName()
    try {
        $proc = Start-Process -FilePath 'java' -ArgumentList ($argList = @('-jar', $jar) + $Args) -NoNewWindow -Wait -RedirectStandardOutput $tmpOut -RedirectStandardError $tmpErr -PassThru
        if (Test-Path $tmpOut) { Get-Content $tmpOut }
        if (Test-Path $tmpErr) { $err = Get-Content $tmpErr; if ($err) { Write-Host $err -ForegroundColor Red } }
    } finally {
        Remove-Item $tmpOut -ErrorAction SilentlyContinue
        Remove-Item $tmpErr -ErrorAction SilentlyContinue
    }
}

try {
    if (-not $Quiet) { Write-Host "\n=== Step 1: Enqueue a simple success job (happy path) ===" -ForegroundColor Magenta }
    Run-Cli --Args @('enqueue','--id','demo-hello','--command','echo hello from queuectl','--max-retries','1') | Out-Null
    Start-Sleep -Seconds $PauseShort

    if (-not $Quiet) { Write-Host "Showing completed jobs and tailing the job log..." -ForegroundColor Magenta }
    Run-Cli --Args @('list','--state','completed')
    if (-not $Quiet) { Write-Host "Log contents for demo-hello:" -ForegroundColor Yellow }
    if (Test-Path '.\logs\demo-hello.log') { Get-Content -Path '.\logs\demo-hello.log' -Tail 50 } elseif (-not $Quiet) { Write-Host "(log not yet created)" }
    Start-Sleep -Seconds ($PauseShort + 1)

    if (-not $Quiet) { Write-Host "\n=== Step 2: Scheduled/delayed job + priority demo ===" -ForegroundColor Magenta }
    $time = (Get-Date).AddSeconds($PauseLong - 2).ToString("o")
    Run-Cli --Args @('enqueue','--id','demo-prio-low','--command','echo low','--priority','1','--max-retries','1') | Out-Null
    Run-Cli --Args @('enqueue','--id','demo-prio-high','--command','echo high','--priority','10','--available_at',$time,'--max-retries','1') | Out-Null
    if (-not $Quiet) { Write-Host "Waiting $PauseLong s for scheduled job to become due..." -ForegroundColor Yellow }
    Start-Sleep -Seconds $PauseLong
    Run-Cli --Args @('list','--state','completed')
    Start-Sleep -Seconds ($PauseShort)

    if (-not $Quiet) { Write-Host "\n=== Step 3: Timeout handling demo ===" -ForegroundColor Magenta }
    # Use ping for a sleep-like command on Windows; timeoutSeconds is enforced by worker
    Run-Cli --Args @('enqueue','--id','demo-timeout','--command','ping -n 10 127.0.0.1 >nul','--timeout-seconds','2','--max-retries','1') | Out-Null
    if (-not $Quiet) { Write-Host "Waiting $($PauseShort * 2)s to observe timeout and worker log..." -ForegroundColor Yellow }
    Start-Sleep -Seconds ($PauseShort * 2)
    Run-Cli --Args @('status')
    Start-Sleep -Seconds ($PauseShort)

    if (-not $Quiet) { Write-Host "\n=== Step 4: Retry + backoff and DLQ demo ===" -ForegroundColor Magenta }
    Run-Cli --Args @('enqueue','--id','demo-fail','--command','no_such_command_12345','--max-retries','2') | Out-Null
    if (-not $Quiet) { Write-Host "Wait and show failed / dead lists. This may take a while depending on backoff settings (default base=2)." -ForegroundColor Yellow }
    # Wait up to $PauseLong*4 seconds, polling for DLQ
    $dlqFound = $false
    for ($i=0; $i -lt ($PauseLong * 4); $i++) {
        Start-Sleep -Seconds 1
        $dlq = & java -jar $jar dlq list
        if ($dlq -match 'demo-fail') { $dlqFound = $true; break }
    }
    if ($dlqFound) {
        if (-not $Quiet) { Write-Host "demo-fail reached DLQ" -ForegroundColor Green }
        & java -jar $jar dlq list
    } else {
        if (-not $Quiet) { Write-Host "demo-fail not found in DLQ within timeout" -ForegroundColor Red }
    }

    Start-Sleep -Seconds $PauseShort

    if (-not $Quiet) { Write-Host "\n=== Step 5: Persistence across restart ===" -ForegroundColor Magenta }
    if (-not $Quiet) { Write-Host "Stopping worker and restarting it to show DB persistence..." -ForegroundColor Yellow }
    Stop-Process -Id $workerProc.Id -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 2
    $workerProc = Start-Process -FilePath 'java' -ArgumentList $workerArgs -RedirectStandardOutput $workerLog -RedirectStandardError $workerLog -PassThru
    Start-Sleep -Seconds 2
    Run-Cli --Args @('list','--state','dead')
    Run-Cli --Args @('list','--state','completed')
    Start-Sleep -Seconds $PauseShort

    if (-not $Quiet) { Write-Host "\n=== Step 6: Metrics & Prometheus endpoint ===" -ForegroundColor Magenta }
    if (-not $Quiet) { Write-Host "Metrics & status (via CLI):" -ForegroundColor Yellow }
    Run-Cli --Args @('status')

    Start-Sleep -Seconds $PauseShort

    if (-not $Quiet) { Write-Host "\nDemo completed. Press Enter to shut down background processes and exit." -ForegroundColor Green }
        if (-not $AutoClose) {
            if (-not $Quiet) { Write-Host "Press Enter to shut down background processes and exit." -ForegroundColor Green }
            Read-Host
        } else {
            if (-not $Quiet) { Write-Host "AutoClose enabled; proceeding to cleanup." -ForegroundColor Yellow }
        }
}
finally {
    if (-not $Quiet) { Write-Host "Cleaning up background processes..." -ForegroundColor Cyan }
    if ($workerProc -and (Get-Process -Id $workerProc.Id -ErrorAction SilentlyContinue)) { Stop-Process -Id $workerProc.Id -Force -ErrorAction SilentlyContinue }
    if ($dashProc -and (Get-Process -Id $dashProc.Id -ErrorAction SilentlyContinue)) { 
        # Stop the visible PowerShell window running the dashboard
        try { Stop-Process -Id $dashProc.Id -Force -ErrorAction SilentlyContinue } catch {}
    }
    if (-not $Quiet) { Write-Host "You can inspect logs: $workerLog and $dashboardLog" -ForegroundColor Yellow }
}
