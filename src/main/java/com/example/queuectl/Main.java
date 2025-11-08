package com.example.queuectl;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Option;

import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.Callable;

@Command(name = "queuectl", mixinStandardHelpOptions = true, version = "queuectl 1.0",
        description = "CLI for queuectl", subcommands = {
    Main.EnqueueCommand.class,
        Main.WorkerCommand.class,
        Main.StatusCommand.class,
        Main.ListCommand.class,
        Main.DLQCommand.class,
    Main.JobCommand.class,
        Main.ConfigCommand.class,
        Main.DashboardCommand.class,
        Main.MonitorCommand.class
})
public class Main implements Runnable {
    private final QueueManager queueManager;
    private final WorkerManager workerManager;
    private final DatabaseManager db;

    public Main() throws SQLException {
        this.db = new DatabaseManager();
        this.queueManager = new QueueManager(db);
        this.workerManager = new WorkerManager(queueManager);
    }

    @Command(name = "dashboard", description = "Start terminal dashboard for monitoring (keeps --port for compatibility, ignored)")
    static class DashboardCommand implements Callable<Integer> {
        @Option(names = {"--port"}, description = "Port to bind the dashboard")
        int port = 8080;

        @Override
        public Integer call() throws Exception {
            Main main = getMain();
            DashboardServer server = new DashboardServer(main.db, port);
            server.start();
            System.out.println("Dashboard running in terminal (note: --port is accepted but ignored)");

            // Block until interrupted (Ctrl+C)
            final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            try {
                latch.await();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            } finally {
                server.stop();
            }
            return 0;
        }

        private Main getMain() throws SQLException { return new Main(); }
    }

    @Command(name = "monitor", description = "Terminal monitor: periodically prints metrics and recent jobs")
    static class MonitorCommand implements Callable<Integer> {
        @Option(names = {"--interval"}, description = "Polling interval in seconds")
        int interval = 3;

        @Option(names = {"--limit"}, description = "Number of jobs to show")
        int limit = 10;

        @Override
        public Integer call() throws Exception {
            Main main = getMain();
            System.out.println("Starting terminal monitor (Ctrl+C to exit)");
            try {
                while (true) {
                    try {
                        System.out.println("\n=== " + java.time.Instant.now().toString() + " ===");
                        // metrics
                        int completed = main.db.getMetric("jobs_completed");
                        int failed = main.db.getMetric("jobs_failed");
                        int dead = main.db.getMetric("jobs_dead");
                        int timedOut = main.db.getMetric("jobs_timed_out");
                        System.out.println(String.format("Metrics: completed=%d failed=%d dead=%d timed_out=%d", completed, failed, dead, timedOut));

                        // show a few recent jobs from various states
                        java.util.List<Job> pending = main.queueManager.listJobs("pending");
                        java.util.List<Job> processing = main.queueManager.listJobs("processing");
                        java.util.List<Job> completedList = main.queueManager.listJobs("completed");
                        java.util.List<Job> deadList = main.queueManager.listJobs("dead");

                        System.out.println("\nProcessing jobs:");
                        int shown = 0;
                        for (Job j : processing) {
                            System.out.printf("%s  state=%s attempts=%d started=%s cmd=%s\n", j.getId(), j.getState(), j.getAttempts(), j.getStartedAt(), j.getCommand());
                            if (++shown >= limit) break;
                        }
                        if (shown == 0) System.out.println("(none)");

                        System.out.println("\nRecent completed jobs (latest first):");
                        shown = 0;
                        for (Job j : completedList) {
                            System.out.printf("%s  finished=%s cmd=%s\n", j.getId(), j.getUpdatedAt(), j.getCommand());
                            if (++shown >= limit) break;
                        }
                        if (shown == 0) System.out.println("(none)");

                        System.out.println("\nDead / DLQ (latest):");
                        shown = 0;
                        for (Job j : deadList) {
                            System.out.printf("%s  attempts=%d last=%s cmd=%s\n", j.getId(), j.getAttempts(), j.getUpdatedAt(), j.getCommand());
                            if (++shown >= limit) break;
                        }
                        if (shown == 0) System.out.println("(none)");

                    } catch (SQLException e) {
                        System.err.println("Error fetching data: " + e.getMessage());
                    }
                    Thread.sleep(interval * 1000L);
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return 0;
            }
        }

        private Main getMain() throws SQLException { return new Main(); }
    }

    public static void main(String[] args) throws Exception {
        Main main = new Main();
        int exitCode = new CommandLine(main).execute(args);
        // If no subcommand executed, show help
        System.exit(exitCode);
    }

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    @Command(name = "enqueue", description = "Enqueue a job from JSON string or from flags/file")
    static class EnqueueCommand implements Callable<Integer> {
        @Parameters(paramLabel = "JOB_JSON", arity = "0..1", description = "Job JSON string")
        private String jobJson;

        @Option(names = {"--file"}, description = "Path to a JSON file containing job")
        private String filePath;

        @Option(names = {"--id"}, description = "Job id (use with --command)")
        private String id;

        @Option(names = {"--command"}, description = "Command to run (use with --id)")
        private String command;

        @Option(names = {"--max-retries"}, description = "Optional max retries for this job")
        private Integer maxRetries;

        @Override
        public Integer call() throws Exception {
            Main main = getMain();
            try {
                if (filePath != null) {
                    // read file content
                    java.nio.file.Path p = java.nio.file.Paths.get(filePath);
                    String content = new String(java.nio.file.Files.readAllBytes(p));
                    main.queueManager.enqueueJob(content);
                    System.out.println("Enqueued job from file: " + filePath);
                    return 0;
                }

                if (id != null && command != null) {
                    main.queueManager.enqueueJobFromFields(id, command, maxRetries);
                    System.out.println("Enqueued job id=" + id + " command='" + command + "'");
                    return 0;
                }

                if (jobJson != null) {
                    main.queueManager.enqueueJob(jobJson);
                    System.out.println("Enqueued job");
                    return 0;
                }

                System.err.println("Please provide job JSON, or --file, or --id and --command");
                return 2;
            } catch (Exception e) {
                System.err.println("Failed to enqueue: " + e.getMessage());
                return 1;
            }
        }

        private Main getMain() throws SQLException {
            return new Main();
        }
    }

    @Command(name = "worker", description = "Manage workers", subcommands = {WorkerCommand.Start.class, WorkerCommand.Stop.class, WorkerCommand.Run.class})
    static class WorkerCommand implements Runnable {
        @Override
        public void run() {
            CommandLine.usage(this, System.out);
        }

        @Command(name = "start", description = "Start worker(s)")
        static class Start implements Callable<Integer> {
            @Option(names = {"--count"}, description = "Number of workers to start")
            int count = 1;

            @Option(names = {"--background"}, description = "Start workers in background daemon process")
            boolean background = true;

            @Override
            public Integer call() throws Exception {
                if (!background) {
                    Main main = getMain();
                    main.workerManager.startWorkers(count);
                    System.out.println("Started " + count + " worker(s) in foreground");
                    return 0;
                }

                // Start a background JVM process that runs `worker run`
                java.net.URL jarUrl = Main.class.getProtectionDomain().getCodeSource().getLocation();
                java.nio.file.Path jarPath = java.nio.file.Paths.get(jarUrl.toURI());
                String javaCmd = "java";
                java.util.List<String> cmd = new java.util.ArrayList<>();
                cmd.add(javaCmd);
                cmd.add("-jar");
                cmd.add(jarPath.toString());
                cmd.add("worker");
                cmd.add("run");
                cmd.add("--count");
                cmd.add(String.valueOf(count));

                ProcessBuilder pb = new ProcessBuilder(cmd);
                // Redirect output to a log file
                java.nio.file.Path log = java.nio.file.Paths.get("worker.log");
                pb.redirectOutput(log.toFile());
                pb.redirectErrorStream(true);
                pb.start();
                System.out.println("Started worker daemon (see worker.log for output).\nUse 'worker stop' to stop the daemon.");
                return 0;
            }

            // no getMain() needed for stop (uses pid file)
            private Main getMain() throws SQLException {
                return new Main();
            }
        }

        @Command(name = "stop", description = "Stop worker(s)")
        static class Stop implements Callable<Integer> {
            @Override
            public Integer call() throws Exception {
                // Attempt to control background daemon via pid file / control socket
                java.nio.file.Path pidFile = java.nio.file.Paths.get(".queuectl_worker.json");
                if (!java.nio.file.Files.exists(pidFile)) {
                    System.out.println("No worker daemon PID file found. No background workers detected.");
                    return 1;
                }
                com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                @SuppressWarnings("unchecked")
                java.util.Map<String,Object> map = om.readValue(java.nio.file.Files.readAllBytes(pidFile), java.util.Map.class);
                Integer port = map.get("port") != null ? ((Number)map.get("port")).intValue() : null;
                Integer pid = map.get("pid") != null ? ((Number)map.get("pid")).intValue() : null;
                boolean stopped = false;
                if (port != null) {
                    // try control socket
                    try (java.net.Socket s = new java.net.Socket("127.0.0.1", port)) {
                        java.io.PrintWriter out = new java.io.PrintWriter(s.getOutputStream(), true);
                        out.println("stop");
                        stopped = true;
                    } catch (Exception e) {
                        // ignore
                    }
                }

                if (!stopped && pid != null) {
                    // fallback: kill process
                    String os = System.getProperty("os.name").toLowerCase();
                    if (os.contains("win")) {
                        new ProcessBuilder("taskkill", "/PID", String.valueOf(pid), "/F").start().waitFor();
                    } else {
                        new ProcessBuilder("kill", "-TERM", String.valueOf(pid)).start().waitFor();
                    }
                    stopped = true;
                }

                if (stopped) {
                    try { java.nio.file.Files.deleteIfExists(pidFile); } catch (Exception ignored) {}
                    System.out.println("Stopped worker daemon");
                    return 0;
                }

                System.err.println("Failed to stop worker daemon");
                return 2;
            }

            private Main getMain() throws SQLException {
                return new Main();
            }
        }

        @Command(name = "run", description = "Run workers in foreground and accept control commands")
        static class Run implements Callable<Integer> {
            @Option(names = {"--count"}, description = "Number of workers to start")
            int count = 1;

            @Option(names = {"--port"}, description = "Control port (0 = auto)")
            int port = 0;

            @Override
            public Integer call() throws Exception {
                Main main = getMain();

                // start workers
                main.workerManager.startWorkers(count);

                // open control server on localhost
                java.net.ServerSocket server = new java.net.ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1"));
                int listenPort = server.getLocalPort();

                // write pid file
                String runtimeName = java.lang.management.ManagementFactory.getRuntimeMXBean().getName();
                int pid = Integer.parseInt(runtimeName.split("@")[0]);
                java.nio.file.Path pidFile = java.nio.file.Paths.get(".queuectl_worker.json");
                com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                java.util.Map<String,Object> info = new java.util.HashMap<>();
                info.put("pid", pid);
                info.put("port", listenPort);
                om.writeValue(pidFile.toFile(), info);

                System.out.println("Worker daemon running (pid=" + pid + ") listening on port " + listenPort);

                try {
                    while (true) {
                        try (java.net.Socket s = server.accept()) {
                            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream()));
                            String line = in.readLine();
                            if (line != null) line = line.trim();
                            if ("stop".equalsIgnoreCase(line)) {
                                System.out.println("Received stop command, shutting down workers...");
                                main.workerManager.stopWorkers();
                                break;
                            } else if ("status".equalsIgnoreCase(line)) {
                                java.io.PrintWriter out = new java.io.PrintWriter(s.getOutputStream(), true);
                                // return JSON with active worker count
                                try {
                                    com.fasterxml.jackson.databind.ObjectMapper om2 = new com.fasterxml.jackson.databind.ObjectMapper();
                                    java.util.Map<String,Object> info2 = new java.util.HashMap<>();
                                    info2.put("workers", main.workerManager.activeWorkerCount());
                                    out.println(om2.writeValueAsString(info2));
                                } catch (Exception e) {
                                    out.println("{}");
                                }
                            }
                        }
                    }
                } finally {
                    try { java.nio.file.Files.deleteIfExists(pidFile); } catch (Exception ignored) {}
                    try { server.close(); } catch (Exception ignored) {}
                }

                System.out.println("Worker daemon exiting");
                return 0;
            }

            private Main getMain() throws SQLException { return new Main(); }
        }
    }

    @Command(name = "status", description = "Show summary of job states & active workers")
    static class StatusCommand implements Callable<Integer> {
        @Override
        public Integer call() throws Exception {
            Main main = getMain();
            try {
                DatabaseManager db = main.db;
                int pending = db.getJobsByState("pending").size();
                int processing = db.getJobsByState("processing").size();
                int completed = db.getJobsByState("completed").size();
                int dead = db.getJobsByState("dead").size();
                int timedOut = db.getMetric("jobs_timed_out");
                System.out.println("Jobs: pending=" + pending + " processing=" + processing + " completed=" + completed + " dead=" + dead + " timed_out=" + timedOut);

                // Show a small table of processing jobs with started_at and processing duration
                java.util.List<Job> processingJobs = db.getJobsByState("processing");
                if (!processingJobs.isEmpty()) {
                    System.out.println("\nProcessing jobs:");
                    System.out.printf("%-36s  %-25s  %-8s  %s%n", "ID", "started_at", "duration_s", "command");
                    for (Job j : processingJobs) {
                        String started = j.getStartedAt() != null ? j.getStartedAt().toString() : j.getUpdatedAt().toString();
                        long dur = java.time.Duration.between(j.getStartedAt() != null ? j.getStartedAt() : j.getUpdatedAt(), java.time.Instant.now()).getSeconds();
                        System.out.printf("%-36s  %-25s  %-8d  %s%n", j.getId(), started, dur, j.getCommand());
                    }
                }

                // If a daemon is running, query it for active workers
                java.nio.file.Path pidFile = java.nio.file.Paths.get(".queuectl_worker.json");
                if (java.nio.file.Files.exists(pidFile)) {
                    com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                    @SuppressWarnings("unchecked")
                    java.util.Map<String,Object> map = om.readValue(java.nio.file.Files.readAllBytes(pidFile), java.util.Map.class);
                    Integer port = map.get("port") != null ? ((Number)map.get("port")).intValue() : null;
                    if (port != null) {
                        try (java.net.Socket s = new java.net.Socket("127.0.0.1", port)) {
                            java.io.PrintWriter out = new java.io.PrintWriter(s.getOutputStream(), true);
                            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream()));
                            out.println("status");
                            String resp = in.readLine();
                            if (resp != null && !resp.isEmpty()) {
                                @SuppressWarnings("unchecked")
                                java.util.Map<String,Object> status = om.readValue(resp, java.util.Map.class);
                                Integer workers = status.get("workers") != null ? ((Number)status.get("workers")).intValue() : null;
                                System.out.println("Active workers (daemon): " + (workers != null ? workers : "unknown"));
                                return 0;
                            }
                        } catch (Exception e) {
                            // fall back to local worker count
                        }
                    }
                }

                System.out.println("Active workers: " + main.workerManager.activeWorkerCount());
                return 0;
            } catch (SQLException e) {
                System.err.println("Failed to get status: " + e.getMessage());
                return 1;
            }
        }

        private Main getMain() throws SQLException {
            return new Main();
        }
    }

    @Command(name = "job", description = "Job related commands", subcommands = {JobCommand.Logs.class})
    static class JobCommand implements Runnable {
        @Override
        public void run() { CommandLine.usage(this, System.out); }

        @Command(name = "logs", description = "Show or tail per-job logs")
        static class Logs implements Callable<Integer> {
            @Parameters(index = "0", description = "Job ID")
            String jobId;

            @Option(names = {"--tail"}, description = "Tail the log (follow) until interrupted")
            boolean tail = false;

            @Option(names = {"--lines"}, description = "Number of lines to show from end (default: all)")
            Integer lines = null;

            @Override
            public Integer call() throws Exception {
                Main main = getMain();
                DatabaseManager db = main.db;
                Job job = db.getJob(jobId);
                if (job == null) {
                    System.err.println("Job not found: " + jobId);
                    return 2;
                }
                String logPath = job.getLogPath();
                if (logPath == null) {
                    System.err.println("No log path recorded for job " + jobId);
                    return 1;
                }

                java.nio.file.Path p = java.nio.file.Paths.get(logPath);
                if (!java.nio.file.Files.exists(p)) {
                    System.err.println("Log file does not exist: " + logPath);
                    return 1;
                }

                if (lines != null && lines > 0) {
                    // Read last N lines
                    java.util.List<String> all = java.nio.file.Files.readAllLines(p);
                    int from = Math.max(0, all.size() - lines);
                    for (int i = from; i < all.size(); i++) System.out.println(all.get(i));
                    if (!tail) return 0;
                } else {
                    // Print whole file
                    java.nio.file.Files.lines(p).forEach(System.out::println);
                    if (!tail) return 0;
                }

                // Tail mode: follow appended content
                try {
                    // Use Tailer to handle UTF-8 decoding and rotation
                    java.util.List<String> last = Tailer.readLastLines(p, lines != null ? lines : Integer.MAX_VALUE);
                    for (String L : last) System.out.println(L);
                    if (!tail) return 0;
                    Tailer.follow(p, (ln) -> System.out.println(ln));
                    return 0;
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return 0;
                } catch (Exception e) {
                    System.err.println("Error tailing log: " + e.getMessage());
                    return 1;
                }
            }

            private Main getMain() throws SQLException { return new Main(); }
        }

        @Command(name = "tail", description = "Platform-native tail for job logs (PowerShell-friendly on Windows)")
        static class Tail implements Callable<Integer> {
            @Parameters(index = "0", description = "Job ID")
            String jobId;

            @Option(names = {"--lines"}, description = "Number of lines to show from end (default: 10)")
            int lines = 10;

            @Override
            public Integer call() throws Exception {
                Main main = getMain();
                DatabaseManager db = main.db;
                Job job = db.getJob(jobId);
                if (job == null) {
                    System.err.println("Job not found: " + jobId);
                    return 2;
                }
                String logPath = job.getLogPath();
                if (logPath == null) {
                    System.err.println("No log path recorded for job " + jobId);
                    return 1;
                }

                java.nio.file.Path p = java.nio.file.Paths.get(logPath);
                if (!java.nio.file.Files.exists(p)) {
                    System.err.println("Log file does not exist: " + logPath);
                    return 1;
                }

                String os = System.getProperty("os.name").toLowerCase();
                ProcessBuilder pb;
                if (os.contains("win")) {
                    // Use PowerShell Get-Content -Wait which behaves well in PowerShell terminals
                    String safePath = logPath.replace("'", "''");
                    String psCmd = String.format("Get-Content -Path '%s' -Tail %d -Wait", safePath, lines);
                    pb = new ProcessBuilder("powershell", "-NoProfile", "-Command", psCmd);
                } else {
                    pb = new ProcessBuilder("tail", "-n", String.valueOf(lines), "-f", logPath);
                }

                pb.inheritIO();
                Process proc = pb.start();
                try {
                    proc.waitFor();
                } catch (InterruptedException ie) {
                    proc.destroyForcibly();
                    Thread.currentThread().interrupt();
                }
                return proc.exitValue();
            }

            private Main getMain() throws SQLException { return new Main(); }
        }
    }

    @Command(name = "list", description = "List jobs by state")
    static class ListCommand implements Callable<Integer> {
        @Option(names = {"--state"}, required = true, description = "State to filter by")
        String state;

        @Override
        public Integer call() throws Exception {
            Main main = getMain();
            try {
                List<Job> jobs = main.queueManager.listJobs(state);
                for (Job j : jobs) {
                    System.out.println(j);
                }
                return 0;
            } catch (SQLException e) {
                System.err.println("Failed to list jobs: " + e.getMessage());
                return 1;
            }
        }

        private Main getMain() throws SQLException {
            return new Main();
        }
    }

    @Command(name = "dlq", description = "Dead Letter Queue commands", subcommands = {DLQCommand.ListCmd.class, DLQCommand.RetryCmd.class})
    static class DLQCommand implements Runnable {
        @Override
        public void run() { CommandLine.usage(this, System.out); }
        @Command(name = "list", description = "List DLQ jobs")
        static class ListCmd implements Callable<Integer> {
            @Override
            public Integer call() throws Exception {
                Main main = getMain();
                java.util.List<Job> jobs = main.queueManager.listJobs("dead");
                for (Job j : jobs) System.out.println(j);
                return 0;
            }

            private Main getMain() throws SQLException { return new Main(); }
        }

        @Command(name = "retry", description = "Retry a DLQ job by id")
        static class RetryCmd implements Callable<Integer> {
            @Parameters(paramLabel = "JOB_ID", description = "Job ID to retry")
            String jobId;

            @Override
            public Integer call() throws Exception {
                Main main = getMain();
                main.queueManager.retryDLQJob(jobId);
                System.out.println("Retried job " + jobId);
                return 0;
            }

            private Main getMain() throws SQLException { return new Main(); }
        }
    }

    @Command(name = "config", description = "Configuration commands", subcommands = {ConfigCommand.Set.class, ConfigCommand.Get.class})
    static class ConfigCommand implements Runnable {
        @Override
        public void run() { CommandLine.usage(this, System.out); }

        @Command(name = "set", description = "Set config key")
        static class Set implements Callable<Integer> {
            @Parameters(index = "0", description = "Key")
            String key;
            @Parameters(index = "1", description = "Value")
            String value;

            @Override
            public Integer call() throws Exception {
                Main main = getMain();
                main.queueManager.setConfig(key, value);
                System.out.println("Set " + key + " = " + value);
                return 0;
            }

            private Main getMain() throws SQLException { return new Main(); }
        }

        @Command(name = "get", description = "Get config key")
        static class Get implements Callable<Integer> {
            @Parameters(paramLabel = "KEY", description = "Key")
            String key;

            @Override
            public Integer call() throws Exception {
                Main main = getMain();
                String v = main.queueManager.getConfig(key);
                System.out.println(key + " = " + v);
                return 0;
            }

            private Main getMain() throws SQLException { return new Main(); }
        }
    }
}
