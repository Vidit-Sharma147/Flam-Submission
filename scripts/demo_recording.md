Demo recording helper

This file explains how to record a single-pass demo showing all core and bonus features.

Steps to record

1. Open your screen recorder and arrange three visible panes/windows:
   - Terminal A: Worker output (foreground or watch the logs)
   - Terminal B: Commands and small checks
   - Browser: Dashboard at http://127.0.0.1:8080/

2. Start recording.

3. Run the demo script (PowerShell):

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\demo_recording.ps1
```

4. The script will:
   - Build the jar if necessary
   - Start the dashboard and worker in background
   - Enqueue a passing job, scheduled job, priority job, timeout job, and failing job (DLQ)
   - Show logs and metrics and pause between steps so you can narrate
   - Wait for you to press Enter at the end, then clean up background processes

5. Stop recording, trim the start/end if desired, and you're done.

Tips

- Use a 1920x1080 canvas and make terminals large enough so text is readable.
- Narrate briefly while each step runs, mention where the evidence is (logs, status, dashboard).
- If you need a shorter recording, run the script once per feature and record snippets.

If you want the script tweaked (longer pauses, different commands, custom backoff timing), tell me which timings you prefer and I will update `scripts/demo_recording.ps1` accordingly.

Script options
- You can pass optional parameters to tweak behavior:
   - `-PauseShort <seconds>` (default 3) — short pauses used between quick steps
   - `-PauseLong <seconds>` (default 10) — longer pause used for scheduled/backoff waits
   - `-SaveLogsToRepo:$true|$false` (default true) — when true, logs are saved to `./logs/ci_*` instead of temp
   - `-Quiet:$true|$false` (default false) — suppress verbose colored output for a cleaner recording

Example: longer pauses and save logs to repo

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\demo_recording.ps1 -PauseShort 4 -PauseLong 15 -SaveLogsToRepo:$true
```
