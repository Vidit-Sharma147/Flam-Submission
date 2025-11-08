package com.example.queuectl;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Terminal-only dashboard: prints periodic snapshots to stdout.
 * The HTTP endpoints have been removed — this server runs purely in the console.
 */
public class DashboardServer {
    private final DatabaseManager db;
    private final int port; // kept for compatibility with existing constructor usage
    private java.util.concurrent.ScheduledExecutorService printer;
    private volatile String lastSnapshot = null;

    public DashboardServer(DatabaseManager db, int port) {
        this.db = db;
        this.port = port;
    }

    public void start() throws IOException {
        System.out.println("Starting terminal-only dashboard (no HTTP) -- console snapshots will appear every 5s");
        printer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "dashboard-printer");
            t.setDaemon(true);
            return t;
        });
        printer.scheduleAtFixedRate(() -> {
            try { printConsoleSnapshot(); } catch (Throwable ignored) {}
        }, 1, 5, java.util.concurrent.TimeUnit.SECONDS);
    }

    public void stop() {
        if (printer != null) {
            try { printer.shutdownNow(); } catch (Exception ignored) {}
        }
        System.out.println("Dashboard stopped");
    }

    private void printConsoleSnapshot() {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("\n[queuectl snapshot] ").append(java.time.Instant.now().toString()).append("\n");
            sb.append("Metrics: ");
            String[] keys = new String[]{"jobs_completed", "jobs_failed", "jobs_dead", "jobs_timed_out"};
            for (String k : keys) {
                try { sb.append(k + "=" + db.getMetric(k) + " "); } catch (SQLException e) { sb.append(k + "=? "); }
            }
            sb.append("\n");
            // show recent jobs (processing, pending, completed, dead) up to 10
            try {
                List<java.util.Map<String,Object>> recent = new ArrayList<>();
                recent.addAll(db.getJobsByStateAsMaps("processing"));
                recent.addAll(db.getJobsByStateAsMaps("pending"));
                recent.addAll(db.getJobsByStateAsMaps("completed"));
                recent.addAll(db.getJobsByStateAsMaps("dead"));
                int shown = 0;
                for (java.util.Map<String,Object> j : recent) {
                    if (shown++ >= 10) break;
                    sb.append(String.format("- %s [%s] attempts=%s cmd=%s\n", j.get("id"), j.get("state"), j.get("attempts"), j.get("command")));
                }
            } catch (SQLException ignored) {}
            String snap = sb.toString();
            // Skip printing if identical to previous snapshot to avoid noisy loops
            if (lastSnapshot != null && lastSnapshot.equals(snap)) return;
            lastSnapshot = snap;
            System.out.println(snap);

            // If a sentinel file .dashboard_stop exists in the current working directory, stop the printer
            try {
                java.nio.file.Path stopFile = java.nio.file.Paths.get(".dashboard_stop");
                if (java.nio.file.Files.exists(stopFile)) {
                    System.out.println("Dashboard sentinel detected (.dashboard_stop) — shutting down printer.");
                    try { printer.shutdownNow(); } catch (Exception ignored) {}
                }
            } catch (Throwable t) {
                // ignore sentinel check errors
            }
        } catch (Throwable t) {
            System.err.println("Dashboard printer error: " + t.getMessage());
        }
    }
}
