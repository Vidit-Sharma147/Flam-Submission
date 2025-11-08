package com.example.queuectl;

import java.io.IOException;
import java.sql.SQLException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class Worker implements Runnable {
    private final QueueManager queueManager;
    private final AtomicBoolean running = new AtomicBoolean(true);

    public Worker(QueueManager queueManager) {
        this.queueManager = queueManager;
    }

    @Override
    public void run() {
        while (running.get()) {
            try {
                Job job = queueManager.dequeueJob();
                if (job != null) {
                    executeJob(job);
                } else {
                    // No jobs available, sleep a bit
                    Thread.sleep(1000);
                }
            } catch (SQLException | InterruptedException e) {
                e.printStackTrace();
            }
        }
    }

    private void executeJob(Job job) {
        try {
            String os = System.getProperty("os.name").toLowerCase();
            ProcessBuilder pb;
            if (os.contains("win")) {
                pb = new ProcessBuilder("cmd", "/c", job.getCommand());
            } else {
                pb = new ProcessBuilder("/bin/sh", "-c", job.getCommand());
            }
            Process process = pb.start();

            // Prepare per-job log file
            java.nio.file.Path logsDir = java.nio.file.Paths.get("logs");
            try {
                java.nio.file.Files.createDirectories(logsDir);
            } catch (Exception ignored) {}
            java.nio.file.Path logFile = logsDir.resolve(job.getId() + ".log");

            // Persist log path in DB so listing shows it
            try {
                queueManager.updateJobLogPath(job.getId(), logFile.toAbsolutePath().toString());
            } catch (SQLException e) {
                // Log and continue
                System.err.println("Failed to persist log path: " + e.getMessage());
            }

            // Stream the process output to both console and the per-job log file
            Thread outPump = new Thread(() -> {
                try (java.io.InputStream in = process.getInputStream();
                     java.io.OutputStream fileOut = new java.io.FileOutputStream(logFile.toFile(), true)) {
                    int b;
                    while ((b = in.read()) != -1) {
                        System.out.write(b);
                        fileOut.write(b);
                    }
                } catch (Exception ignored) {}
            });
            Thread errPump = new Thread(() -> {
                try (java.io.InputStream in = process.getErrorStream();
                     java.io.OutputStream fileOut = new java.io.FileOutputStream(logFile.toFile(), true)) {
                    int b;
                    while ((b = in.read()) != -1) {
                        System.err.write(b);
                        fileOut.write(b);
                    }
                } catch (Exception ignored) {}
            });
            outPump.start();
            errPump.start();

            int exitCode;
            boolean timedOut = false;
            if (job.getTimeoutSeconds() != null) {
                // Wait with timeout and kill if it exceeds the allowed runtime
                boolean finished = process.waitFor(job.getTimeoutSeconds(), TimeUnit.SECONDS);
                if (!finished) {
                    timedOut = true;
                    System.err.println("Job " + job.getId() + " timed out after " + job.getTimeoutSeconds() + "s, terminating process.");
                    // First try a graceful destroy
                    process.destroy();
                    try {
                        if (!process.waitFor(5, TimeUnit.SECONDS)) {
                            // Force kill if still alive
                            process.destroyForcibly();
                            process.waitFor();
                        }
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                }
                // process should have exited by now (or throw when querying exitValue)
                try {
                    exitCode = process.exitValue();
                } catch (IllegalThreadStateException itse) {
                    // If still running for some reason, treat as failure
                    exitCode = -1;
                }
            } else {
                exitCode = process.waitFor();
            }

            try { outPump.join(); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            try { errPump.join(); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }

            if (timedOut) {
                // Use explicit timeout-aware failure path so metrics increment appropriately
                queueManager.failJobWithTimeout(job.getId());
            } else {
                if (exitCode == 0) {
                    queueManager.completeJob(job.getId());
                } else {
                    queueManager.failJob(job.getId());
                }
            }
        } catch (IOException | InterruptedException | SQLException e) {
            try {
                queueManager.failJob(job.getId());
            } catch (SQLException ex) {
                ex.printStackTrace();
            }
        }
    }

    public void stop() {
        running.set(false);
    }
}
