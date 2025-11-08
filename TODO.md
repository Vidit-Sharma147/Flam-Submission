# queuectl — Live TODO / Progress Tracker

This file is maintained by the assistant and will be updated as work progresses.

Last updated: 2025-11-06T11:15:00Z

## High-level TODOs

- [x] Project scaffolding and dependencies (Maven, Picocli, SQLite, Jackson)
- [x] Core model and persistence (`Job`, `DatabaseManager`)
- [x] Queue logic (`QueueManager`) with retry scheduling
- [x] Worker implementation (`Worker`) and `WorkerManager` to run threads
- [x] Picocli CLI entrypoint and commands (`Main`)
- [x] Exponential backoff + DLQ support
- [x] Persistence migration for `available_at` column
- [x] PowerShell-friendly enqueue (flags/file) to avoid quoting issues
- [x] README with usage examples
- [x] Build and smoke tests (local)
- [ ] Cross-process worker management (daemon / PID / control socket)
- [ ] Add test/demo script that validates enqueue -> processing -> DLQ flows
- [ ] Add job output logging and timeouts (optional enhancements)

## Detailed task list (tracked)

1. Review codebase & plan
	- Status: done
	- Notes: Read Java sources (`Job`, `DatabaseManager`, `QueueManager`, `Worker`). Planned changes.

2. Add `available_at` support
	- Status: done
	- Files: `Job.java`, `DatabaseManager.java`

3. Make fetchPendingJob atomic
	- Status: done
	- Notes: implemented transactional select+update to mark processing atomically.

4. Non-blocking retry scheduling
	- Status: done
	- Files: `DatabaseManager.scheduleRetry`, updated `QueueManager.failJob` to use it.

5. WorkerManager and lifecycle improvements
	- Status: done
	- Files: `WorkerManager.java` (start/stop within a process)

6. CLI (Picocli) implementation
	- Status: done
	- Files: `Main.java`
	- Commands implemented: `enqueue`, `worker start`, `worker stop`, `status`, `list`, `dlq list`, `dlq retry`, `config set/get`.

7. Quoting-friendly enqueue (PowerShell)
	- Status: done
	- Notes: `enqueue` now supports `--file <path>` or `--id <id> --command <cmd>` or positional JSON.

8. Build & smoke test
	- Status: done
	- Notes: Adjusted `pom.xml` compile target for the current environment to build and tested `java -jar ... enqueue`.

9. Cross-process worker control
	- Status: not started
	- Next steps: choose approach (daemon + PID file, background process manager, or control socket). I'll implement one on your choice.

10. Tests & demo script
	 - Status: not started
	 - Next steps: add a small script that enqueues success/failure jobs and demonstrates retries and DLQ.

11. Polish (logging, timeouts, metrics)
	 - Status: not started

## How I will keep this file updated

- I will update the statuses here as I progress on tasks.
- For major commits/changes I'll add a timestamped note under the corresponding task.

If you want any change to the task granularity or a preferred next task (daemon vs demo script), tell me and I'll start it and update this file.
