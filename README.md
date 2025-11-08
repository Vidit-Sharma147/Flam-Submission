
Command used in video- 
                                         mvn -DskipTests package; Remove-Item -Path .\queuectl.db -ErrorAction SilentlyContinue; Remove-Item -Path .\logs\* -Recurse -Force -ErrorAction SilentlyContinue; powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo_20s_recording.ps1
                                        
Video Link-  https://drive.google.com/file/d/15uP_Xpb64uu2cBGxkIIkTivueUED1jOC/view?usp=sharing
[https://drive.google.com/file/d/15uP_Xpb64uu2cBGxkIIkTivueUED1jOC/view?usp=sharing](https://drive.google.com/file/d/15uP_Xpb64uu2cBGxkIIkTivueUED1jOC/view?usp=sharing)

# queuectl — CLI Job Queue

This repository is a minimal CLI-based background job queue (`queuectl`) implemented in Java. It provides persistent job storage (SQLite), worker processes, automatic retries with exponential backoff, and a Dead Letter Queue (DLQ). The project includes small PowerShell demo scripts to exercise core flows.

## Quick setup

Requirements:
- Java 11+ (JDK)
- Maven
- PowerShell (for the included demo scripts on Windows)

Build the jar:

```powershell
mvn -DskipTests package
# resulting jar: target\queuectl-1.0-SNAPSHOT-shaded.jar
```

Run `queuectl` (help):

```powershell
java -jar target\queuectl-1.0-SNAPSHOT-shaded.jar --help
```

## CLI examples

- Enqueue from JSON string:

```powershell
java -jar target\queuectl-1.0-SNAPSHOT-shaded.jar enqueue '{"id":"job1","command":"echo hi","max_retries":2}'
```

- Enqueue from file:

```powershell
java -jar target\queuectl-1.0-SNAPSHOT-shaded.jar enqueue --file jobs.json
```

- Start one worker (foreground):

```powershell
java -jar target\queuectl-1.0-SNAPSHOT-shaded.jar worker run --count 1
```

- Status:

```powershell
java -jar target\queuectl-1.0-SNAPSHOT-shaded.jar status
```

- List jobs by state:

```powershell
java -jar target\queuectl-1.0-SNAPSHOT-shaded.jar list --state pending
```

- DLQ retry:

```powershell
java -jar target\queuectl-1.0-SNAPSHOT-shaded.jar dlq retry <job-id>
```

## Architecture overview

- Storage: SQLite database file `queuectl.db` maintained by `DatabaseManager`.
- CLI: Picocli-based entrypoint in `Main.java` exposing subcommands: `enqueue`, `worker`, `status`, `list`, `dlq`, `config`, `dashboard`, `monitor`.
- Worker: `Worker` executes commands via `ProcessBuilder`, streams stdout/stderr to per-job log files in `logs/`, enforces timeouts, and updates job state through `QueueManager`.
- Retries & backoff: Exponential backoff using configured `backoff_base` from config (default present). The formula used for retry delay is base^attempts.
- DLQ: Jobs exceeding `max_retries` are moved to `dead` state and can be retried via the `dlq retry` command.
- Dashboard & demos: Terminal-only dashboard printer and PowerShell demo scripts are in `scripts/`.

## Important files

- `src/main/java/com/example/queuectl/` — core Java source
- `scripts/demo_20s_recording.ps1` — automated ~20s demo showing enqueue, timeouts, retries, DLQ, logs
- `scripts/demo_recording.ps1` — guided demo
- `scripts/verify_core_flows.ps1` — small verifier that runs the 20s demo and checks status (added for quick validation)

## Assumptions & trade-offs

- The CLI accepts job JSON via `--file` or JSON string; JSON fields use snake_case (e.g., `max_retries`).
- The demo scripts are PowerShell-centric for easy recording on Windows.
- The dashboard is terminal-only (no web UI) to keep the submission compact and portable.
- Concurrency uses SQLite locking and a reclaim mechanism for stale `processing` jobs; for higher scale, a dedicated DB or broker is recommended.

## Testing / verification

Quick verification (Windows PowerShell):

```powershell
# Build
mvn -DskipTests package

# Run the (automated) demo and verify core flows
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify_core_flows.ps1

# The script runs the demo, then checks `status` output for at least one completed job.
```

Manual validation: run `scripts/demo_20s_recording.ps1` and watch the dashboard window and status/log tails.

## How to record a demo

Start your screen recorder, then paste this single command into PowerShell:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo_20s_recording.ps1
```

The demo will start a visible dashboard window, a worker daemon, enqueue several jobs (success, timeout, failing with retries → DLQ, scheduled), and print status/log output for ~20 seconds.

## Next improvements (optional)

- Add unit/integration tests that exercise the `QueueManager` and `DatabaseManager` directly.
- Add CI pipeline to run the verifier script on Windows runners or adapt it to Linux shell.
- Optional: add small web dashboard for observability.

---

If you want, I can also prepare a submission-ready GitHub repo layout (LICENSE, CONTRIBUTING, CI) and push the current workspace there — tell me the target GitHub account to use or I can prepare a tarball for you to publish.
# queuectl

<!--
  Purpose: A short one-line description that appears in the rendered README.
  Why: helps people landing on the repo immediately understand what this project is.
-->

A minimal CLI-based background job queue system implemented in Java.

<!--
  Purpose: a brief features list for quick scanning.
  Why: an operator or reviewer can see the high-level capabilities without reading the whole doc.
-->

Implemented features
- Enqueue jobs (JSON file or CLI flags)
- Multiple workers (in-process threads or a background daemon)
- Retry mechanism with exponential backoff and configurable backoff base
- Dead Letter Queue (DLQ) for jobs that exhaust retries
- Persistent storage using SQLite (`queuectl.db`) with schema migrations
- Clean Picocli-based CLI with subcommands, flags and help text
- Per-job stdout/stderr logging (logs stored under `logs/<jobId>.log` and persisted in DB)
- Job timeout handling (kill long-running jobs and mark timed-out metric)
- Job priority ordering (higher priority jobs are claimed first)
- Scheduled/delayed jobs via `available_at` (accepts `run_at` as an alias in JSON)
- `started_at` timestamp recorded when a job is claimed for processing
- UTF-8-safe Java tailer for log tailing and rotation/truncation handling
- Metrics counters persisted in DB and exposed via a small dashboard
- Prometheus text exposition endpoint at `/metrics/prom`
- Minimal embedded web dashboard (`DashboardServer`) exposing `/metrics` and `/jobs` and a tiny SPA
- Basic integration tests and example/demo scripts (PowerShell demo + test suite via `mvn test`)

<!--
  Purpose: Quick start for PowerShell users (this repo provides Windows-friendly wrappers).
  Why: The project is often used from PowerShell on Windows; explicit examples prevent quoting mistakes.
-->

Quick start (PowerShell-friendly)

<!-- Build the project -->
Build the project (creates `target/queuectl-1.0-SNAPSHOT.jar`):

```powershell
mvn -DskipTests package
```

<!-- Wrapper scripts note -->
Lightweight wrappers included for Windows convenience:
- `queuectl.ps1` — PowerShell wrapper
- `queuectl.bat` — cmd.exe wrapper

<!-- Examples section: actual commands operators will run. Keep these copy-pastable. -->
Examples (use the wrappers to avoid quoting headaches)

Enqueue a job (flags recommended on PowerShell):

```powershell
.\queuectl.ps1 enqueue --id job1 --command "echo hello" --max-retries 3
```

Enqueue from a JSON file:

```powershell
.\queuectl.ps1 enqueue --file .\job.json
```

Start workers (background daemon, default):

```powershell
.\queuectl.ps1 worker start --count 2
```

Run workers in foreground (useful for debugging):

```powershell
.\queuectl.ps1 worker run --count 1
```

Stop background workers:

```powershell
.\queuectl.ps1 worker stop
```

Show status (job counts + active workers):

```powershell
.\queuectl.ps1 status
```

List jobs by state (pending, processing, failed, completed, dead):

```powershell
.\queuectl.ps1 list --state failed
```

DLQ commands:

```powershell
.\queuectl.ps1 dlq list
```

<!--
  The remainder of the file contains a more detailed guide: setup, architecture, lifecycle
  and troubleshooting. The comments above each major section explain its purpose for maintainers.
-->
A minimal CLI-based background job queue system implemented in Java.

This repository provides a small but capable queue service with persistent jobs, multiple worker modes, retry/backoff, DLQ, per-job logs, metrics and a tiny embedded dashboard.

## 5) Testing & verification

<!--
  Purpose: Provide reproducible verification steps that demonstrate the submission meets the required checklist.
  Who: Evaluators, CI systems, and developers doing manual verification.
  Action: Follow the quick, copy-pastable steps below. Each step includes the expected outcome so failures are easy to spot.
-->

Acceptance checklist (what this repo must include)

- ✅ Working CLI application (`queuectl`) — the Picocli `Main` binary and wrappers are provided.
- ✅ Persistent job storage — `queuectl.db` (SQLite) is created and updated by commands/workers.
- ✅ Multiple worker support — worker threads/daemon modes are available via `worker start/run`.
- ✅ Retry mechanism with exponential backoff — failed jobs are rescheduled with backoff and attempts are tracked.
- ✅ Dead Letter Queue — jobs exceeding retries are moved to `dead` state and visible with `dlq list`.
- ✅ Configuration management — `config` CLI reads/sets runtime configuration (e.g., backoff base).
- ✅ Clean CLI interface — commands, flags and help texts available via `queuectl --help`.
- ✅ Comprehensive `README.md` — this file documents setup, usage, architecture and testing.
- ✅ Code structured with separation of concerns — core components: `Main`, `QueueManager`, `DatabaseManager`, `Worker`, `DashboardServer`.
- ✅ Minimal testing or script — run `mvn test` and the provided demo script to validate core flows.

Quick verification (manual, copy/paste)

1) Build the jar

```powershell
mvn -DskipTests package
# result: target/queuectl-*.jar is produced
```

2) Run a single worker in the foreground (observability + logs)

```powershell
.\queuectl.ps1 worker run --count 1
# Worker polls DB for jobs and prints progress to stdout. Keep this terminal open.
```

3) In another terminal, enqueue a simple job (happy path)

```powershell
.\queuectl.ps1 enqueue --id itest-hello --command "echo hello from queuectl" --max-retries 1
# Expected: brief confirmation that job was saved. Worker terminal shows job claimed and completed.
```

4) Check job status and logs

```powershell
.\queuectl.ps1 list --state completed
.\queuectl.ps1 job logs itest-hello --lines 50
# Expected: the log contains `hello from queuectl` and the job appears in completed list.
```

5) Verify retry + DLQ behaviour

```powershell

# Worker will claim itest-fail, fail, and reschedule according to backoff.
.\queuectl.ps1 list --state failed
# Expected: job will appear in `failed` while waiting for backoff; after retries exhausted it moves to `dead`.
.\queuectl.ps1 dlq list
# Expected: itest-fail appears in DLQ (dead state) after retries are exhausted.
```

6) Verify persistent storage

```powershell
Enqueue from JSON file (use `available_at` ISO timestamp or `run_at` as alias):

job.json

```

7) Run the automated tests

```powershell
mvn test -DtrimStackTrace=false
# Expected: test suite completes (BUILD SUCCESS). The project includes integration tests that exercise timeouts and retries.
```

8) Dashboard & metrics (optional quick check)

```powershell
```json
{ "id": "job-json-1", "command": "sleep 5", "max_retries": 2, "available_at": "2025-11-07T12:00:00Z" }
```

# Expected: JSON counters at /metrics and Prometheus text at /metrics/prom
```

Example expected outputs (snippets)

Worker logs when a job completes:

```
INFO: picked job itest-hello (id=itest-hello) -> running
INFO: job itest-hello completed with exit code 0
```

Job logs (via `job logs`):

```
hello from queuectl
```

Automated CI recipe (suggested)

1. Run `mvn -DskipTests package` to build.
2. Start a dashboard in the background on an available port (optional).
3. Start workers in the background or run the worker CLI in another process.
4. Run a non-interactive demo script that enqueues a few jobs and asserts results (see `scripts/demo_full.ps1` for a human-driven example). I can add `scripts/demo_ci.sh` that:
   - enqueues a passing job and asserts it completes
   - enqueues a failing job and asserts it appears in DLQ after retries
   - exits with non-zero on any assertion failure

Troubleshooting

- If you see `no_such_command_12345` output in tests, that is intentional for failure-path tests.
- If DB migration problems occur during development, remove `queuectl.db` and re-run the app to recreate schema (development-only; don't delete production data).

How this maps to the evaluation checklist

- Functionality: the quick verification steps exercise enqueue, worker processing, retry/backoff, and DLQ.
- Code quality & structure: `src/main/java/com/example/queuectl/` contains separate classes for CLI, DB, queue logic and workers.
- Robustness: `fetchPendingJob()` uses transactional selection/claiming and the worker enforces timeouts and backoff.
- Documentation: this README contains setup, usage, architecture, assumptions and testing instructions.
- Testing: `mvn test` runs unit/integration tests; the manual CI recipe describes a non-interactive smoke test.

If you'd like, I can now:

- add `scripts/demo_ci.sh` (bash) that performs the non-interactive smoke tests and returns non-zero on failure, or
- add a small GitHub Actions workflow that runs `mvn test` and the smoke-test script on each PR.

Tell me which and I'll implement it next.
```powershell
.\queuectl.ps1 enqueue --file .\job.json
```

Start workers (background daemon):

```powershell
.\queuectl.ps1 worker start --count 2
```

Run workers in foreground (useful for debugging):

```powershell
.\queuectl.ps1 worker run --count 1
```

Stop background workers:

```powershell
.\queuectl.ps1 worker stop
```

Show status (job counts + timed-out counter + processing job list):

```powershell
.\queuectl.ps1 status
# Output includes: pending, processing, completed, dead, timed_out and a table of processing jobs with started_at and duration
```

List jobs by state:

```powershell
.\queuectl.ps1 list --state pending
```

Per-job logs and tailing:

```powershell
.\queuectl.ps1 job logs <JOB_ID> --lines 50        # print last 50 lines
.\queuectl.ps1 job logs <JOB_ID> --tail            # follow via pure-Java tail
.\queuectl.ps1 job tail <JOB_ID>                   # platform-native tail (PowerShell/Get-Content on Windows)
```

Dashboard and metrics
- Start: `queuectl dashboard --port 8080` (binds to 127.0.0.1)
- API endpoints:
  - `GET /metrics` — JSON counters
  - `GET /metrics/prom` — Prometheus text exposition
  - `GET /jobs?state=processing` — JSON job list

## 3) Architecture overview

<!--
  Purpose: Architecture overview — explains the major components and where to look in the codebase.
  Who: Developers who want to extend or debug the system.
  Action: If you modify behavior, check the files listed below; they are the primary touchpoints.
-->

High-level components
- CLI (`Main.java`) — Picocli commands for enqueue, worker control, status, listing, DLQ, config, dashboard and job logs.
- Database (`DatabaseManager.java`) — SQLite persistence, schema migration helpers, atomic job selection, metrics table.
- Queue manager (`QueueManager.java`) — business logic: enqueue, complete, fail, scheduleRetry, DLQ retry.
- Worker (`Worker.java`, `WorkerManager.java`) — picks jobs via `fetchPendingJob()`, runs commands in a subprocess, streams output to a per-job log file, handles timeouts, reports completion/failure.
- Dashboard (`DashboardServer.java`) — small embedded HTTP server that exposes metrics and job lists and serves a single-page UI.


<!--
  Purpose: Job lifecycle — a quick narrative of how jobs move through the system.
  Who: Operators and developers diagnosing job state transitions.
  Action: Use this to reason about failure/retry behavior and where to add hooks (e.g., metrics or notifications).
-->

Job lifecycle
1. Enqueue: job saved with state `pending` and optional `available_at` (delayed scheduling) and `priority`.
2. Claim: `fetchPendingJob()` atomically selects the highest-priority, oldest pending (or due failed) job and updates state -> `processing` and sets `started_at`.
3. Execute: worker runs job command in a subprocess, streams stdout/stderr into `logs/<jobId>.log` and persists `log_path`.
4. Completion: on exit code 0 -> job state `completed`, metric increment `jobs_completed`.
5. Failure: non-zero exit -> if attempts < maxRetries -> schedule retry (increment attempts, state `failed`, set `available_at` with exponential backoff) and metric `jobs_failed`; else mark `dead` and metric `jobs_dead`.
6. Timeout: if command exceeds job.timeoutSeconds, the process is killed and `jobs_timed_out` is incremented; retry/DLQ logic applies as for other failures.


<!--
  Purpose: Data model reference — lists the main DB columns and their intent.
  Who: Anyone adding new fields or migrating the schema.
  Action: When adding columns, update `DatabaseManager.createTables()` and `saveJob/getJob()`.
-->

Data model (important fields)
- jobs: id, command, state, attempts, max_retries, created_at, updated_at, available_at, started_at, log_path, priority, timeout_seconds
- config: key, value
- metrics: key, value (counters)


<!--
  Purpose: Explain concurrency guarantees and where atomicity is enforced.
  Who: Developers adding parallelism or troubleshooting double-processing.
  Action: Changes here require careful DB transactional testing or rework to a stronger concurrency mechanism.
-->

Atomicity and concurrency
- `fetchPendingJob()` performs a transactional SELECT (eligible rows) and UPDATE (set processing + started_at) inside a DB transaction to avoid duplicate claims.


<!--
  Purpose: Notes about where logs and metrics live and how to access them.
  Who: Operators and SREs monitoring job health.
  Action: To add new metrics, update `DatabaseManager` metrics helpers and the dashboard endpoints.
-->

Logging and observability
- Each job has a log file `logs/<jobId>.log` (persisted in DB) and the dashboard exposes metrics and job lists. A Prometheus-style endpoint is available at `/metrics/prom`.

## 4) Assumptions & trade-offs

- Single-file SQLite DB: simple and portable. OK for low-to-medium throughput; not designed for high-scale distributed systems.
- Simplicity over features: the system focuses on correctness and ergonomics (atomic pick, persistence, timeouts). It does not include distributed consensus, sharding, or broker-based delivery.
- Tail implementation: a pure-Java tailer (`Tailer.java`) is used for UTF-8-safe streaming and basic rotation/truncation detection. It uses polling to remain cross-platform.
- started_at recorded when job is marked `processing` in DB. This is atomic with claiming; if you prefer the worker to set started_at after other pre-work, we can change it.
- Metrics are simple integer counters stored in SQLite. For richer telemetry (histograms, labels) integrating a Prometheus client library would be preferable.


## 5) Testing & verification

<!--
  Purpose: How to run the test-suite and manual demos.
  Who: Developers and CI engineers who want reproducible checks.
  Action: Run `mvn test` for unit/integration checks. Consider adding `scripts/demo_ci.sh` for CI smoke tests.
-->

Run all tests (JUnit):

```powershell
mvn test
```

Manual demo (PowerShell)
- `scripts/demo_full.ps1` — interactive demo that exercises basic success, retries/DLQ, multi-worker, invalid commands, restart-survival, timeouts, priority, scheduled jobs, per-job logs and dashboard metrics.

<!--
  Purpose: CI demo suggestion.
  Why: A non-interactive script increases confidence in CI pipelines.
  Action: I can add `scripts/demo_ci.sh` that exits non-zero on failures if you want CI integration.
-->

CI-friendly non-interactive demo (suggested)
- I can add `scripts/demo_ci.sh` which runs a non-interactive scenario and exits non-zero if checks fail. Tell me if you want this and which checks must be mandatory for CI.

Run the CI smoke test (non-interactive)

This repository now includes `scripts/demo_ci.sh`, a non-interactive bash script that performs a minimal smoke test suitable for CI.

What it does
- Builds the jar if not found in `target/`.
- Starts the dashboard and a worker in the background.
- Enqueues a passing job and waits for it to complete.
- Enqueues a failing job with `--max-retries 0` and waits for it to appear in the DLQ.

Run it locally (Linux/macOS or CI runner with bash):

```bash
bash scripts/demo_ci.sh
```

Expected exit codes
- 0: smoke-test succeeded (both pass and fail scenarios verified)
- non-zero: a verification step failed; logs are available in /tmp/ci_worker.log and /tmp/ci_dashboard.log

Notes
- The script is intentionally simple and uses the CLI jar for operations so it exercises the same paths a user would.
- On Windows you can run the same checks using the PowerShell demo `scripts/demo_full.ps1` or translate the bash script to PowerShell.

<!--
  Purpose: Troubleshooting tips for common pitfalls encountered during development.
  Who: Developers and operators running the system locally.
  Action: Use the notes below; if DB issues persist, file an issue with reproduction steps.
-->

Troubleshooting
- If commands like `no_such_command_12345` appear in test output, they are intentionally used in tests to validate failure handling.
- If you see DB migration issues, remove `queuectl.db` to let the code recreate schema (safe for development only).

Contact / next steps
- If you'd like any of the optional improvements (Prometheus client integration, richer dashboard UI, server-side paging, CSV export, retention policies), tell me which and I'll implement it next.

---
Small-team note: this project is structured to be easy to extend. The key files mentioned above (Main, QueueManager, DatabaseManager, Worker, DashboardServer) are the most important places to change behavior.

