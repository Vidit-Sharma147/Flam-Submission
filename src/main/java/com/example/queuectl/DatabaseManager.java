package com.example.queuectl;

import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class DatabaseManager {
    private static final String DB_URL = "jdbc:sqlite:queuectl.db";
    private Connection connection;

    public DatabaseManager() throws SQLException {
        connection = DriverManager.getConnection(DB_URL);
        createTables();
    }

    private void createMetricsTableIfNotExists() throws SQLException {
        String createMetrics = "CREATE TABLE IF NOT EXISTS metrics (key TEXT PRIMARY KEY, value INTEGER NOT NULL)";
        try (Statement stmt = connection.createStatement()) {
            stmt.execute(createMetrics);
        }
    // initialize some counters
    incrementMetricIfNotExists("jobs_completed");
    incrementMetricIfNotExists("jobs_failed");
    incrementMetricIfNotExists("jobs_dead");
    incrementMetricIfNotExists("jobs_timed_out");
    }

    private void incrementMetricIfNotExists(String key) throws SQLException {
        String sql = "INSERT OR IGNORE INTO metrics (key, value) VALUES (?, 0)";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, key);
            pstmt.executeUpdate();
        }
    }

    public void incrementMetric(String key) throws SQLException {
        String sql = "UPDATE metrics SET value = value + 1 WHERE key = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, key);
            pstmt.executeUpdate();
        }
    }

    public int getMetric(String key) throws SQLException {
        String sql = "SELECT value FROM metrics WHERE key = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, key);
            ResultSet rs = pstmt.executeQuery();
            if (rs.next()) return rs.getInt("value");
        }
        return 0;
    }

    private void createTables() throws SQLException {
        String createJobsTable = "CREATE TABLE IF NOT EXISTS jobs (" +
                "id TEXT PRIMARY KEY," +
                "command TEXT NOT NULL," +
                "state TEXT NOT NULL," +
                "attempts INTEGER NOT NULL," +
                "max_retries INTEGER NOT NULL," +
                "created_at TEXT NOT NULL," +
                "updated_at TEXT NOT NULL," +
                "available_at TEXT," +
                "log_path TEXT," +
                "priority INTEGER DEFAULT 0," +
                "timeout_seconds INTEGER," +
                "started_at TEXT" +
                ");";
        String createConfigTable = "CREATE TABLE IF NOT EXISTS config (" +
                "key TEXT PRIMARY KEY," +
                "value TEXT NOT NULL" +
                ");";
        try (Statement stmt = connection.createStatement()) {
            stmt.execute(createJobsTable);
            stmt.execute(createConfigTable);
        }
        // Ensure available_at, log_path, priority, timeout_seconds columns exist for older DBs
    ensureColumnExists("jobs", "available_at");
        ensureColumnExists("jobs", "log_path");
        ensureColumnExists("jobs", "priority");
        ensureColumnExists("jobs", "timeout_seconds");
    ensureColumnExists("jobs", "started_at");
        // Create metrics table
        createMetricsTableIfNotExists();
        // Insert default config if not exists
        setConfigIfNotExists("max_retries", "3");
        setConfigIfNotExists("backoff_base", "2");
        // TTL (seconds) after which a 'processing' job is considered stale and eligible for reclaim
        setConfigIfNotExists("processing_ttl_seconds", "30");
    }

    private void setConfigIfNotExists(String key, String value) throws SQLException {
        String sql = "INSERT OR IGNORE INTO config (key, value) VALUES (?, ?)";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, key);
            pstmt.setString(2, value);
            pstmt.executeUpdate();
        }
    }

    public void saveJob(Job job) throws SQLException {
        String sql = "INSERT OR REPLACE INTO jobs (id, command, state, attempts, max_retries, created_at, updated_at, available_at, log_path, priority, timeout_seconds, started_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, job.getId());
            pstmt.setString(2, job.getCommand());
            pstmt.setString(3, job.getState());
            pstmt.setInt(4, job.getAttempts());
            pstmt.setInt(5, job.getMaxRetries());
            pstmt.setString(6, job.getCreatedAt().toString());
            pstmt.setString(7, job.getUpdatedAt().toString());
            if (job.getAvailableAt() != null) {
                pstmt.setString(8, job.getAvailableAt().toString());
            } else {
                pstmt.setNull(8, Types.VARCHAR);
            }
            if (job.getLogPath() != null) {
                pstmt.setString(9, job.getLogPath());
            } else {
                pstmt.setNull(9, Types.VARCHAR);
            }
            pstmt.setInt(10, job.getPriority());
            if (job.getTimeoutSeconds() != null) pstmt.setInt(11, job.getTimeoutSeconds()); else pstmt.setNull(11, Types.INTEGER);
            if (job.getStartedAt() != null) pstmt.setString(12, job.getStartedAt().toString()); else pstmt.setNull(12, Types.VARCHAR);
            pstmt.executeUpdate();
        }
    }

    public Job getJob(String id) throws SQLException {
        String sql = "SELECT * FROM jobs WHERE id = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, id);
            ResultSet rs = pstmt.executeQuery();
            if (rs.next()) {
                Job job = new Job();
                job.setId(rs.getString("id"));
                job.setCommand(rs.getString("command"));
                job.setState(rs.getString("state"));
                job.setAttempts(rs.getInt("attempts"));
                job.setMaxRetries(rs.getInt("max_retries"));
                job.setCreatedAt(Instant.parse(rs.getString("created_at")));
                job.setUpdatedAt(Instant.parse(rs.getString("updated_at")));
                String avail = rs.getString("available_at");
                if (avail != null) {
                    job.setAvailableAt(Instant.parse(avail));
                }
                String lp = rs.getString("log_path");
                if (lp != null) job.setLogPath(lp);
                job.setPriority(rs.getInt("priority"));
                int to = rs.getInt("timeout_seconds");
                if (!rs.wasNull()) job.setTimeoutSeconds(to);
                String started = rs.getString("started_at");
                if (started != null) job.setStartedAt(Instant.parse(started));
                return job;
            }
        }
        return null;
    }

    public List<Job> getJobsByState(String state) throws SQLException {
        List<Job> jobs = new ArrayList<>();
        String sql = "SELECT * FROM jobs WHERE state = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, state);
            ResultSet rs = pstmt.executeQuery();
            while (rs.next()) {
                Job job = new Job();
                job.setId(rs.getString("id"));
                job.setCommand(rs.getString("command"));
                job.setState(rs.getString("state"));
                job.setAttempts(rs.getInt("attempts"));
                job.setMaxRetries(rs.getInt("max_retries"));
                job.setCreatedAt(Instant.parse(rs.getString("created_at")));
                job.setUpdatedAt(Instant.parse(rs.getString("updated_at")));
                String avail = rs.getString("available_at");
                if (avail != null) {
                    job.setAvailableAt(Instant.parse(avail));
                }
                String lp = rs.getString("log_path");
                if (lp != null) job.setLogPath(lp);
                job.setPriority(rs.getInt("priority"));
                int to2 = rs.getInt("timeout_seconds");
                if (!rs.wasNull()) job.setTimeoutSeconds(to2);
                String started = rs.getString("started_at");
                if (started != null) job.setStartedAt(Instant.parse(started));
                jobs.add(job);
            }
        }
        return jobs;
    }

    /**
     * Return jobs as plain maps (no Job class) to avoid classloading issues when queried from
     * different classloader contexts (e.g., embedded HTTP handler threads).
     */
    public List<java.util.Map<String,Object>> getJobsByStateAsMaps(String state) throws SQLException {
        List<java.util.Map<String,Object>> out = new ArrayList<>();
        String sql = "SELECT * FROM jobs WHERE state = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, state);
            ResultSet rs = pstmt.executeQuery();
            while (rs.next()) {
                java.util.Map<String,Object> m = new java.util.HashMap<>();
                m.put("id", rs.getString("id"));
                m.put("command", rs.getString("command"));
                m.put("state", rs.getString("state"));
                m.put("attempts", rs.getInt("attempts"));
                m.put("max_retries", rs.getInt("max_retries"));
                m.put("created_at", rs.getString("created_at"));
                m.put("updated_at", rs.getString("updated_at"));
                String avail = rs.getString("available_at"); if (avail != null) m.put("available_at", avail);
                String lp = rs.getString("log_path"); if (lp != null) m.put("log_path", lp);
                m.put("priority", rs.getInt("priority"));
                int to2 = rs.getInt("timeout_seconds"); if (!rs.wasNull()) m.put("timeout_seconds", to2);
                String started = rs.getString("started_at"); if (started != null) m.put("started_at", started);
                out.add(m);
            }
        }
        return out;
    }

    public synchronized Job fetchPendingJob() throws SQLException {
        // Atomically fetch a pending job or a failed job whose available_at is due, and mark it processing
        String now = Instant.now().toString();
        try {
            connection.setAutoCommit(false);
            // Prefer higher priority first, then older created_at
            String pickSql = "SELECT id FROM jobs WHERE (state = 'pending' OR (state = 'failed' AND (available_at IS NULL OR available_at <= ?))) ORDER BY priority DESC, created_at ASC LIMIT 1";
            try (PreparedStatement pickStmt = connection.prepareStatement(pickSql)) {
                pickStmt.setString(1, now);
                ResultSet rs = pickStmt.executeQuery();
                if (rs.next()) {
                    String id = rs.getString("id");
                    String updSql = "UPDATE jobs SET state = 'processing', updated_at = ?, started_at = ? WHERE id = ? AND (state = 'pending' OR state = 'failed')";
                    try (PreparedStatement upd = connection.prepareStatement(updSql)) {
                        upd.setString(1, now);
                        upd.setString(2, now);
                        upd.setString(3, id);
                        int updated = upd.executeUpdate();
                        if (updated == 1) {
                            connection.commit();
                            return getJob(id);
                        }
                    }
                }
            }
            // If nothing picked, try to reclaim stale processing jobs (older than processing_ttl_seconds)
            // This helps when a worker died while processing a job and left it stuck in 'processing'.
            String ttlStr = getConfig("processing_ttl_seconds");
            int ttl = 30;
            try { if (ttlStr != null) ttl = Integer.parseInt(ttlStr); } catch (Exception ignored) {}
            Instant cutoff = Instant.now().minusSeconds(ttl);
            String staleSql = "SELECT id FROM jobs WHERE state = 'processing' AND started_at <= ? ORDER BY started_at ASC LIMIT 1";
            try (PreparedStatement staleStmt = connection.prepareStatement(staleSql)) {
                staleStmt.setString(1, cutoff.toString());
                ResultSet srs = staleStmt.executeQuery();
                if (srs.next()) {
                    String staleId = srs.getString("id");
                    // Schedule an immediate retry (delay = 0) which will increment attempts and set state='failed' with available_at = now
                    scheduleRetry(staleId, 0);
                    // After scheduling retry, try picking again in this transaction
                    try (PreparedStatement pickStmt2 = connection.prepareStatement(pickSql)) {
                        // Use a fresh 'now' to ensure available_at comparisons include the retry we just scheduled
                        String now2 = Instant.now().toString();
                        pickStmt2.setString(1, now2);
                        ResultSet rs2 = pickStmt2.executeQuery();
                        if (rs2.next()) {
                            String id2 = rs2.getString("id");
                            String updSql2 = "UPDATE jobs SET state = 'processing', updated_at = ?, started_at = ? WHERE id = ? AND (state = 'pending' OR state = 'failed')";
                            try (PreparedStatement upd2 = connection.prepareStatement(updSql2)) {
                                upd2.setString(1, now);
                                upd2.setString(2, now);
                                upd2.setString(3, id2);
                                int updated2 = upd2.executeUpdate();
                                if (updated2 == 1) {
                                    connection.commit();
                                    return getJob(id2);
                                }
                            }
                        }
                    }
                }
            }
            connection.commit();
        } catch (SQLException e) {
            try {
                if (connection != null && !connection.getAutoCommit()) {
                    connection.rollback();
                }
            } catch (SQLException ignore) {
            }
            throw e;
        } finally {
            connection.setAutoCommit(true);
        }
        return null;
    }

    public void updateJobState(String id, String state) throws SQLException {
        String sql = "UPDATE jobs SET state = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, state);
            pstmt.setString(2, Instant.now().toString());
            pstmt.setString(3, id);
            pstmt.executeUpdate();
        }
    }

    public void incrementAttempts(String id) throws SQLException {
        String sql = "UPDATE jobs SET attempts = attempts + 1, updated_at = ? WHERE id = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, Instant.now().toString());
            pstmt.setString(2, id);
            pstmt.executeUpdate();
        }
    }

    public void updateJobLogPath(String id, String logPath) throws SQLException {
        String sql = "UPDATE jobs SET log_path = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            if (logPath != null) pstmt.setString(1, logPath); else pstmt.setNull(1, Types.VARCHAR);
            pstmt.setString(2, Instant.now().toString());
            pstmt.setString(3, id);
            pstmt.executeUpdate();
        }
    }

    public void scheduleRetry(String id, long delaySeconds) throws SQLException {
        // Mark job as failed and set available_at for retry; increment attempts
        String sql = "UPDATE jobs SET attempts = attempts + 1, state = 'failed', available_at = ?, updated_at = ? WHERE id = ?";
        Instant availableAt = Instant.now().plusSeconds(delaySeconds);
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, availableAt.toString());
            pstmt.setString(2, Instant.now().toString());
            pstmt.setString(3, id);
            pstmt.executeUpdate();
        }
    }

    private void ensureColumnExists(String table, String column) throws SQLException {
        String pragma = "PRAGMA table_info(" + table + ");";
        try (Statement stmt = connection.createStatement(); ResultSet rs = stmt.executeQuery(pragma)) {
            boolean found = false;
            while (rs.next()) {
                String colName = rs.getString("name");
                if (column.equals(colName)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                String alter = "ALTER TABLE " + table + " ADD COLUMN " + column + " TEXT";
                try (Statement alterStmt = connection.createStatement()) {
                    alterStmt.execute(alter);
                }
            }
        }
    }

    public String getConfig(String key) throws SQLException {
        String sql = "SELECT value FROM config WHERE key = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, key);
            ResultSet rs = pstmt.executeQuery();
            if (rs.next()) {
                return rs.getString("value");
            }
        }
        return null;
    }

    public void setConfig(String key, String value) throws SQLException {
        String sql = "INSERT OR REPLACE INTO config (key, value) VALUES (?, ?)";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, key);
            pstmt.setString(2, value);
            pstmt.executeUpdate();
        }
    }

    public void close() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }
}
