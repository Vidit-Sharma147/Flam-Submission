# Demo: show a long failed backoff window so 'list --state failed' is visible
# - Enqueues a failing job
# - Marks it failed with a 30s backoff using Admin utility
# - Shows it in 'failed'
# - Starts a worker, waits for the backoff to pass, and shows outcome

$scriptRoot = Split-Path -Parent $MyInvocation.MyCommand.Definition
$jar = Join-Path $scriptRoot 'target\queuectl-1.0-SNAPSHOT.jar'
if (-not (Test-Path $jar)) {
    Write-Output "Jar not found; building..."
    mvn -DskipTests package
}

$jobId = "demo-long-" + (Get-Random -Maximum 10000)
Write-Output "Enqueueing job $jobId (will exit 1)"
& java -jar $jar enqueue --id $jobId --command "exit 1" --max-retries 3

$delay = 30
Write-Output "Marking job as failed with ${delay}s backoff via Admin"
& java -cp $jar com.example.queuectl.Admin fail-set-available $jobId $delay

Write-Output "Listing failed jobs (should include $jobId):"
& java -jar $jar list --state failed

Write-Output "Starting worker daemon (background)"
Start-Process -FilePath java -ArgumentList '-jar',$jar,'worker','run','--count','1' -NoNewWindow

Write-Output "Waiting $($delay + 5) seconds for available_at to pass..."
Start-Sleep -Seconds ($delay + 5)

Write-Output "After wait: listing states"
& java -jar $jar list --state pending
& java -jar $jar list --state processing
& java -jar $jar list --state completed
& java -jar $jar list --state dead

Write-Output "Stopping worker daemon"
& java -jar $jar worker stop

Write-Output "Demo complete. Check logs/ for per-job log file (if job was processed)."
