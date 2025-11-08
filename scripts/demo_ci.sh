#!/usr/bin/env bash
set -euo pipefail

# CI smoke test script (non-interactive)
# - builds the jar (if not present)
# - starts a dashboard and a worker in background
# - enqueues a passing job and waits for completion
# - enqueues a failing job with max_retries=0 and waits for it to appear in DLQ
# - exits 0 on success, non-zero on failure

JAR="$(ls target/queuectl-*.jar 2>/dev/null | head -n1 || true)"
if [ -z "$JAR" ]; then
  echo "Jar not found in target/, building..."
  mvn -DskipTests package
  JAR="$(ls target/queuectl-*.jar | head -n1)"
fi

echo "Using JAR: $JAR"

# ensure clean DB for the CI run
DB=queuectl.db
if [ -f "$DB" ]; then
  echo "Removing existing $DB"
  rm -f "$DB"
fi

# start dashboard and worker
nohup java -jar "$JAR" dashboard --port 8080 > /tmp/ci_dashboard.log 2>&1 &
DASH_PID=$!
nohup java -jar "$JAR" worker run --count 1 > /tmp/ci_worker.log 2>&1 &
WORKER_PID=$!

cleanup() {
  echo "Cleaning up..."
  kill "$WORKER_PID" "$DASH_PID" >/dev/null 2>&1 || true
}
trap cleanup EXIT

sleep 1

# enqueue a passing job
echo "Enqueue passing job..."
java -jar "$JAR" enqueue --id ci-pass --command "echo ci-pass" --max-retries 1

# wait for completion
for i in $(seq 1 30); do
  if java -jar "$JAR" list --state completed | grep -q ci-pass; then
    echo "ci-pass completed"
    break
  fi
  sleep 1
  if [ "$i" -eq 30 ]; then
    echo "ERROR: ci-pass did not complete within timeout"
    exit 3
  fi
done

# enqueue a failing job that should go straight to DLQ (no retries)
echo "Enqueue failing job..."
java -jar "$JAR" enqueue --id ci-fail --command "false" --max-retries 0

for i in $(seq 1 30); do
  if java -jar "$JAR" dlq list | grep -q ci-fail; then
    echo "ci-fail reached DLQ"
    exit 0
  fi
  sleep 1
done

echo "ERROR: ci-fail did not reach DLQ within timeout"
exit 4
