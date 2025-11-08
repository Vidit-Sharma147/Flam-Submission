# Demo script for queuectl
# Demonstrates:
# 1. Basic job completes successfully.
# 2. Failed job retries with backoff and moves to DLQ.
# 3. Multiple workers process jobs without overlap.
# 4. Invalid commands fail gracefully.
# 5. Job data survives restart.
# Also demonstrates: timeouts, priority, scheduled jobs, per-job logs, metrics, and the minimal dashboard.

Set-StrictMode -Version Latest

$root = Split-Path -Parent $MyInvocation.MyCommand.Definition
Push-Location $root\..  # repo root

function Find-Jar {
    $jar = Get-ChildItem -Path target -Filter "*.jar" -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $jar) { return $null }
    return $jar.FullName
}

function Build-JarIfNeeded {
    $jar = Find-Jar
    if (-not $jar) {
        Write-Host "Building project (mvn package)..."
        mvn -q package
        $jar = Find-Jar
        if (-not $jar) { throw "Failed to build jar" }
    }
    return $jar
}

# Helper to run the CLI (java -jar ...)
function Run-CLI {
    param([string[]]$Args)
    $jar = Build-JarIfNeeded
    $a = @("-jar", $jar) + $Args
    Write-Host "-> java $($a -join ' ')"
    & java @a
}

# Clean DB + logs
if (Test-Path "queuectl.db") { Remove-Item "queuectl.db" -Force }
if (Test-Path "logs") { Remove-Item -Recurse -Force "logs" }
if (Test-Path ".queuectl_worker.json") { Remove-Item ".queuectl_worker.json" -Force }

$jar = Build-JarIfNeeded
Write-Host "Using jar: $jar`n"

# Start minimal dashboard
Write-Host "Starting dashboard on http://127.0.0.1:8080"
$dashProc = Start-Process -FilePath java -ArgumentList @('-jar', $jar, 'dashboard', '--port', '8080') -PassThru
Start-Sleep -Seconds 1

# Start worker daemon with 2 workers using the CLI 'worker start' which spawns a background JVM
Write-Host "Starting worker daemon (2 workers)"
Run-CLI @('worker', 'start', '--count', '2')
Start-Sleep -Seconds 2

# Ensure backoff base small for demo
Run-CLI @('config', 'set', 'backoff_base', '1')

$isWindows = $env:OS -eq 'Windows_NT'
$successCmd = 'exit 0'
$failCmd = 'exit 1'
$invalidCmd = 'no_such_command_12345'
$sleepCmd = $isWindows ? 'powershell -Command "Start-Sleep -s 5; exit 0"' : 'sleep 5'

Write-Host "\n=== 1) Basic job completes ==="
Run-CLI @('enqueue', '--id', 'demo-ok-1', '--command', $successCmd, '--max-retries', '1')
Start-Sleep -Seconds 1

# Wait for completion (poll)
for ($i=0; $i -lt 10; $i++) {
    Start-Sleep -Seconds 1
    $out = Run-CLI @('list', '--state', 'completed')
    if ($LASTEXITCODE -eq 0 -and $out -match 'demo-ok-1') { Write-Host "demo-ok-1 completed"; break }
}

Write-Host "\n=== 2) Failed job retries and moves to DLQ ==="
# Enqueue a job that fails; set max_retries 2 and backoff_base 1 so retries are fast
Run-CLI @('enqueue', '--id', 'demo-fail-1', '--command', $failCmd, '--max-retries', '2')

# Poll until job appears in dead
for ($i=0; $i -lt 30; $i++) {
    Start-Sleep -Seconds 1
    $dead = Run-CLI @('list', '--state', 'dead')
    if ($dead -match 'demo-fail-1') { Write-Host "demo-fail-1 is dead (DLQ)"; break }
}

Write-Host "\n=== 3) Multiple workers process jobs without overlap ==="
# Enqueue multiple quick jobs
for ($n=0; $n -lt 6; $n++) { Run-CLI @('enqueue', '--id', "demo-multi-$n", '--command', $successCmd, '--max-retries', '1') }
Start-Sleep -Seconds 1
# Wait for all to complete
for ($t=0; $t -lt 20; $t++) {
    Start-Sleep -Seconds 1
    $done = Run-CLI @('list', '--state', 'completed')
    $count = ($done | Select-String -Pattern 'demo-multi-' -AllMatches).Matches.Count
    if ($count -ge 6) { Write-Host "All multi jobs completed ($count)"; break }
}

Write-Host "\n=== 4) Invalid commands fail gracefully ==="
Run-CLI @('enqueue', '--id', 'demo-bad-1', '--command', $invalidCmd, '--max-retries', '2')
# Wait until dead
for ($i=0; $i -lt 30; $i++) {
    Start-Sleep -Seconds 1
    $dead = Run-CLI @('list', '--state', 'dead')
    if ($dead -match 'demo-bad-1') { Write-Host "demo-bad-1 is dead as expected"; break }
}

Write-Host "\n=== 5) Job survives restart ==="
# Enqueue a job, then restart worker daemon
Run-CLI @('enqueue', '--id', 'demo-survive-1', '--command', $successCmd, '--max-retries', '1')
Start-Sleep -Seconds 1

Write-Host "Stopping worker daemon"
Run-CLI @('worker', 'stop')
Start-Sleep -Seconds 2
Write-Host "Starting worker daemon (1 worker)"
Run-CLI @('worker', 'start', '--count', '1')

# Wait for survive job to complete
for ($i=0; $i -lt 15; $i++) {
    Start-Sleep -Seconds 1
    $out = Run-CLI @('list', '--state', 'completed')
    if ($out -match 'demo-survive-1') { Write-Host "demo-survive-1 completed after restart"; break }
}

Write-Host "\n=== Timeout handling demo ==="
# Create JSON job with timeout_seconds and a long sleep command
$timeoutJob = @{
    id = 'demo-timeout-1'
    command = $sleepCmd
    max_retries = 2
    timeout_seconds = 1
}
$timeoutJson = ConvertTo-Json $timeoutJob -Compress
$timeoutFile = Join-Path $PSScriptRoot '..' 'tmp_timeout.json'
Set-Content -Path $timeoutFile -Value $timeoutJson -Encoding UTF8
Run-CLI @('enqueue', '--file', $timeoutFile)
Start-Sleep -Seconds 1

Write-Host "Waiting for jobs_timed_out metric to increase..."
for ($i=0; $i -lt 20; $i++) {
    Start-Sleep -Seconds 1
    try { $m = Invoke-RestMethod -UseBasicParsing 'http://127.0.0.1:8080/metrics' } catch { $m = $null }
    if ($m -and $m.jobs_timed_out -gt 0) { Write-Host "jobs_timed_out = $($m.jobs_timed_out)"; break }
}

Write-Host "\n=== Priority queues demo ==="
# Enqueue two jobs with different priorities via JSON: high-priority should run first
$low = @{ id='demo-pr-low'; command=$successCmd; max_retries=1; priority=0 }
$high = @{ id='demo-pr-high'; command=$successCmd; max_retries=1; priority=10 }
$low | ConvertTo-Json -Compress | Set-Content -Path (Join-Path $PSScriptRoot '..' 'tmp_pr_low.json') -Encoding UTF8
$high | ConvertTo-Json -Compress | Set-Content -Path (Join-Path $PSScriptRoot '..' 'tmp_pr_high.json') -Encoding UTF8
Run-CLI @('enqueue', '--file', (Join-Path $PSScriptRoot '..' 'tmp_pr_low.json'))
Run-CLI @('enqueue', '--file', (Join-Path $PSScriptRoot '..' 'tmp_pr_high.json'))
Start-Sleep -Seconds 1
# List recent completed jobs and show order
Start-Sleep -Seconds 3
Run-CLI @('list', '--state', 'completed') | Select-String -Pattern 'demo-pr-'

Write-Host "\n=== Scheduled / delayed jobs (run_at) demo ==="
$runAt = ([DateTime]::UtcNow.AddSeconds(8)).ToString('o')
$scheduled = @{ id='demo-sched-1'; command=$successCmd; max_retries=1; available_at=$runAt }
$scheduled | ConvertTo-Json -Compress | Set-Content -Path (Join-Path $PSScriptRoot '..' 'tmp_sched.json') -Encoding UTF8
Run-CLI @('enqueue', '--file', (Join-Path $PSScriptRoot '..' 'tmp_sched.json'))
Write-Host "Scheduled job should run after $runAt (UTC). Waiting..."
for ($i=0; $i -lt 15; $i++) {
    Start-Sleep -Seconds 1
    $done = Run-CLI @('list', '--state', 'completed')
    if ($done -match 'demo-sched-1') { Write-Host "Scheduled job ran"; break }
}

Write-Host "\n=== Per-job logs and tailing ==="
Run-CLI @('job', 'logs', 'demo-ok-1', '--lines', '20')

Write-Host "Tailing demo-ok-1 (short, 3s)..."
# Tail in background for a few seconds
$tailProc = Start-Process -FilePath java -ArgumentList @('-jar', $jar, 'job', 'tail', 'demo-ok-1', '--lines', '10') -NoNewWindow -PassThru
Start-Sleep -Seconds 3
try { $tailProc.Kill() } catch { }

Write-Host "\n=== Metrics snapshot from dashboard ==="
try { $metrics = Invoke-RestMethod -UseBasicParsing 'http://127.0.0.1:8080/metrics' } catch { $metrics = $null }
if ($metrics) { $metrics | ConvertTo-Json -Depth 5; } else { Write-Host "Metrics endpoint not reachable" }

Write-Host "\nDemo finished. Cleaning up..."
# Stop worker daemon and dashboard
Run-CLI @('worker', 'stop')
Start-Sleep -Seconds 1
try { Stop-Process -Id $dashProc.Id -Force } catch { }

Pop-Location

Write-Host "Done."
