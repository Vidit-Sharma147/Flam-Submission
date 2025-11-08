<#
Quick 20-second demo script for queuectl.
Usage: Start your recorder immediately after running this script.
Example:
  powershell -ExecutionPolicy Bypass -File .\scripts\demo_20s_recording.ps1

The script will:
- Build the jar if missing
- Start the terminal dashboard in a visible PowerShell window
- Start a worker daemon (background)
- Configure a fast retry/backoff (backoff_base=1)
- Enqueue a short set of jobs to show: success, timeout, failing (DLQ), scheduled
- Poll status/logs briefly and then exit within ~20s
#>

param(
    [int]$MaxSeconds = 20,
    [switch]$SaveLogsToRepo = $true,
    [switch]$Quiet = $false
)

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

$timestamp = (Get-Date).ToString('yyyyMMdd_HHmmss')
if ($SaveLogsToRepo) {
    New-Item -ItemType Directory -Path logs -Force | Out-Null
    $workerLog = Join-Path (Get-Location) "logs\ci_worker_$timestamp.log"
    $workerErr = Join-Path (Get-Location) "logs\ci_worker_${timestamp}.err"
} else {
    $workerLog = Join-Path $env:TEMP "queuectl_worker_$timestamp.log"
    $workerErr = Join-Path $env:TEMP "queuectl_worker_${timestamp}.err"
}

# Start dashboard visible
$pwdPath = (Get-Location).Path
$windowTitle = "queuectl-demo-20s-$timestamp"
$dashCmd = "Set-Location -Path '$pwdPath'; [Console]::Title = '$windowTitle'; java -jar '$jar' dashboard"
$dashProc = Start-Process -FilePath 'powershell' -ArgumentList '-NoProfile','-NoExit','-ExecutionPolicy','Bypass','-Command',$dashCmd -WorkingDirectory $pwdPath -WindowStyle Normal -PassThru
Start-Sleep -Milliseconds 750

# Start worker in background
if (-not $Quiet) { Write-Host "Starting worker daemon (background)..." -ForegroundColor Cyan }
$workerArgs = @('-jar', $jar, 'worker', 'run', '--count', '1')
$workerProc = Start-Process -FilePath 'java' -ArgumentList $workerArgs -RedirectStandardOutput $workerLog -RedirectStandardError $workerErr -PassThru
Start-Sleep -Milliseconds 500

# Helper to run CLI commands
function Run-Cli {
    param([string[]]$Args)
    $cmd = @('java','-jar',$jar) + $Args
    if (-not $Quiet) { Write-Host "> $($cmd -join ' ')" -ForegroundColor Gray }
    $tmpOut = [System.IO.Path]::GetTempFileName()
    $tmpErr = [System.IO.Path]::GetTempFileName()
    try {
        $argList = @('-jar', $jar) + $Args
        $proc = Start-Process -FilePath 'java' -ArgumentList $argList -NoNewWindow -Wait -RedirectStandardOutput $tmpOut -RedirectStandardError $tmpErr -PassThru
        if (Test-Path $tmpOut) { $o = Get-Content $tmpOut -Raw; if ($o) { $o } }
        if (Test-Path $tmpErr) { $e = Get-Content $tmpErr -Raw; if ($e) { Write-Host $e -ForegroundColor Red } }
        if (Test-Path $tmpOut) { return Get-Content $tmpOut -Raw } else { return "" }
    } finally {
        Remove-Item $tmpOut -ErrorAction SilentlyContinue
        Remove-Item $tmpErr -ErrorAction SilentlyContinue
    }
}

# Make retry/backoff immediate so retries happen inside 20s
Run-Cli --Args @('config','set','backoff_base','1') | Out-Null

# Start time
$start = Get-Date

    # Enqueue jobs quickly using small JSON files (CLI enqueue supports --file)
    $jobsDir = Join-Path (Get-Location) 'jobs_tmp'
    New-Item -ItemType Directory -Path $jobsDir -Force | Out-Null

    $j1 = @{
        id = 'demo-quick-success'
        command = 'echo quick-success'
        max_retries = 1
    }
    $f1 = Join-Path $jobsDir 'demo-quick-success.json'
    $json = $j1 | ConvertTo-Json -Depth 5
    [System.IO.File]::WriteAllText($f1, $json, (New-Object System.Text.UTF8Encoding($false)))
    Run-Cli --Args @('enqueue','--file',$f1) | Out-Null

    $j2 = @{
        id = 'demo-quick-timeout'
        command = 'powershell -Command "Start-Sleep -s 5; Write-Output \"slept\"; exit 0"'
        timeout_seconds = 1
        max_retries = 1
    }
    $f2 = Join-Path $jobsDir 'demo-quick-timeout.json'
    $json = $j2 | ConvertTo-Json -Depth 5
    [System.IO.File]::WriteAllText($f2, $json, (New-Object System.Text.UTF8Encoding($false)))
    Run-Cli --Args @('enqueue','--file',$f2) | Out-Null

    $j3 = @{
        id = 'demo-quick-fail'
        command = 'no_such_command_12345'
        max_retries = 2
    }
    $f3 = Join-Path $jobsDir 'demo-quick-fail.json'
    $json = $j3 | ConvertTo-Json -Depth 5
    [System.IO.File]::WriteAllText($f3, $json, (New-Object System.Text.UTF8Encoding($false)))
    Run-Cli --Args @('enqueue','--file',$f3) | Out-Null

    # Use UTC with millisecond precision (Z) so Java Instant parser handles it reliably
    $avail = (Get-Date).AddSeconds(2).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ss.fffZ')
    $j4 = @{
        id = 'demo-quick-sched'
        command = 'echo scheduled'
        available_at = $avail
        max_retries = 1
    }
    $f4 = Join-Path $jobsDir 'demo-quick-sched.json'
    $json = $j4 | ConvertTo-Json -Depth 5
    [System.IO.File]::WriteAllText($f4, $json, (New-Object System.Text.UTF8Encoding($false)))
    Run-Cli --Args @('enqueue','--file',$f4) | Out-Null

# Poll status and small sleeps until MaxSeconds elapsed
$elapsed = 0
while ($elapsed -lt $MaxSeconds) {
    Start-Sleep -Seconds 1
    $elapsed = (Get-Date -UFormat %s) - (Get-Date $start -UFormat %s)
    # Print compact status
    $status = Run-Cli --Args @('status')
    Write-Host "=== status @ ${elapsed}s ==="
    Write-Host $status
    # Tail logs (if created)
    if (Test-Path ".\logs\demo-quick-success.log") { Write-Host "--- demo-quick-success.log ---"; Get-Content ".\logs\demo-quick-success.log" -Tail 10 }
    if (Test-Path ".\logs\demo-quick-timeout.log") { Write-Host "--- demo-quick-timeout.log ---"; Get-Content ".\logs\demo-quick-timeout.log" -Tail 10 }
    if (Test-Path ".\logs\demo-quick-fail.log") { Write-Host "--- demo-quick-fail.log ---"; Get-Content ".\logs\demo-quick-fail.log" -Tail 10 }
    if (Test-Path ".\logs\demo-quick-sched.log") { Write-Host "--- demo-quick-sched.log ---"; Get-Content ".\logs\demo-quick-sched.log" -Tail 10 }
}

# Signal dashboard to stop gracefully
New-Item -Path . -Name .dashboard_stop -ItemType File -Force | Out-Null
Start-Sleep -Milliseconds 500

# Cleanup background worker
try { Stop-Process -Id $workerProc.Id -Force -ErrorAction SilentlyContinue } catch {}

# Remove sentinel
try { Remove-Item .dashboard_stop -ErrorAction SilentlyContinue } catch {}

if (-not $Quiet) { Write-Host "Demo finished (approx $MaxSeconds seconds). Logs: $workerLog" -ForegroundColor Green }

Exit 0
