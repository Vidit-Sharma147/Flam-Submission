#!/usr/bin/env pwsh
<#
Simple verifier: runs the automated 20s demo then checks `status` output
for at least one completed job. Exits 0 on success, 1 on failure.
#>

$jar = Get-ChildItem -Path .\target -Filter "queuectl-*-shaded.jar" | Select-Object -Last 1
if (-not $jar) {
    Write-Error "Could not find shaded jar under target/. Build with: mvn -DskipTests package"
    exit 2
}

Write-Output "Using jar: $($jar.FullName)"

# Run demo (this will spawn a dashboard window and worker; takes ~20s)
Write-Output "Running automated demo..."
powershell -NoProfile -ExecutionPolicy Bypass -File .\demo_20s_recording.ps1

# After demo, run `status` and parse completed count
$status = & java -jar $jar.FullName status 2>&1
Write-Output "status output:`n$status"

$m = [regex]::Match($status, 'completed=(\d+)')
if ($m.Success) {
    $completed = [int]$m.Groups[1].Value
    Write-Output "Completed jobs: $completed"
    if ($completed -ge 1) {
        Write-Output "VERIFIER: success"
        exit 0
    } else {
        Write-Error "VERIFIER: no completed jobs"
        exit 1
    }
} else {
    Write-Error "VERIFIER: could not parse status output"
    exit 1
}
