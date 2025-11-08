#!/usr/bin/env pwsh
# Demo script for queuectl (PowerShell)
# This script builds the jar, starts a background worker daemon, enqueues a successful and a failing job,
# waits for processing/retries, lists DLQ, and stops the daemon.

set -e

Write-Host "Building project..."
mvn -DskipTests package | Out-Null

$JAR = "target\queuectl-1.0-SNAPSHOT.jar"

Write-Host "Starting worker daemon (2 workers)..."
java -jar $JAR worker start --count 2
Start-Sleep -Seconds 1

Write-Host "Setting config: max_retries=2, backoff_base=2"
java -jar $JAR config set max_retries 2
java -jar $JAR config set backoff_base 2

Write-Host "Enqueueing successful job (demo-ok)..."
java -jar $JAR enqueue --id demo-ok --command "echo demo-ok"

Write-Host "Enqueueing failing job (demo-fail)..."
# Use a command that returns non-zero. On Windows use cmd /c exit 1 via the command string.
java -jar $JAR enqueue --id demo-fail --command "exit 1"

Write-Host "Waiting 8 seconds for processing and retries..."
Start-Sleep -Seconds 8

Write-Host "Listing completed jobs:"
java -jar $JAR list --state completed

Write-Host "Listing DLQ (dead) jobs:"
java -jar $JAR dlq list

Write-Host "Stopping worker daemon..."
java -jar $JAR worker stop

Write-Host "Demo finished. Check worker.log and queuectl.db for details."
