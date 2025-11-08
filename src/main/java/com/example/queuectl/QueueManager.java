package com.example.queuectl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

public class QueueManager {
    private final DatabaseManager db;
    private final ObjectMapper objectMapper;

    public QueueManager(DatabaseManager db) {
        this.db = db;
        this.objectMapper = new ObjectMapper();
        // Support snake_case JSON (e.g., max_retries, created_at) and Java Time types
        this.objectMapper.setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public void enqueueJob(String jobJson) throws Exception {
        // Accept alias 'run_at' in JSON by normalizing into 'available_at' before binding
        com.fasterxml.jackson.databind.JsonNode node = objectMapper.readTree(jobJson);
        if (node.get("available_at") == null && node.get("run_at") != null) {
            ((com.fasterxml.jackson.databind.node.ObjectNode)node).set("available_at", node.get("run_at"));
        }
        Job job = objectMapper.treeToValue(node, Job.class);
        // Ensure file-provided jobs have a default state
        if (job.getState() == null) {
            job.setState("pending");
        }
        int maxRetries = Integer.parseInt(db.getConfig("max_retries"));
        job.setMaxRetries(maxRetries);
        job.setCreatedAt(Instant.now());
        job.setUpdatedAt(Instant.now());
        db.saveJob(job);
    }

    public void enqueueJobFromFields(String id, String command, Integer maxRetries) throws SQLException {
        Job job = new Job();
        job.setId(id);
        job.setCommand(command);
        job.setState("pending");
        job.setAttempts(0);
        if (maxRetries != null) {
            job.setMaxRetries(maxRetries);
        } else {
            job.setMaxRetries(Integer.parseInt(db.getConfig("max_retries")));
        }
        job.setCreatedAt(Instant.now());
        job.setUpdatedAt(Instant.now());
        db.saveJob(job);
    }

    public Job dequeueJob() throws SQLException {
        return db.fetchPendingJob();
    }

    public void completeJob(String jobId) throws SQLException {
        db.updateJobState(jobId, "completed");
        try { db.incrementMetric("jobs_completed"); } catch (Exception ignored) {}
    }

    public void failJob(String jobId) throws SQLException {
        Job job = db.getJob(jobId);
        if (job != null) {
            // We'll increment attempts inside scheduleRetry. If this failure exhausts retries,
            // increment attempts and mark dead immediately so the job is visible in 'failed'/'dead' states.
                if (job.getAttempts() + 1 >= job.getMaxRetries()) {
                // increment attempts and mark dead
                db.incrementAttempts(jobId);
                db.updateJobState(jobId, "dead");
                    try { db.incrementMetric("jobs_dead"); } catch (Exception ignored) {}
            } else {
                // Schedule retry with exponential backoff (non-blocking). scheduleRetry will
                // increment attempts and set state='failed' with an available_at.
                int backoffBase = Integer.parseInt(db.getConfig("backoff_base"));
                // Use the upcoming attempt number for backoff calculation (1-based)
                long delaySeconds = (long) Math.pow(backoffBase, job.getAttempts() + 1);
                db.scheduleRetry(jobId, delaySeconds);
                try { db.incrementMetric("jobs_failed"); } catch (Exception ignored) {}
            }
        }
    }

    /**
     * Called when a job has been terminated due to exceeding its timeout.
     * Increments the timed-out metric and delegates to the normal failure handling
     * (which will schedule retries / move to dead as appropriate).
     */
    public void failJobWithTimeout(String jobId) throws SQLException {
        try { db.incrementMetric("jobs_timed_out"); } catch (Exception ignored) {}
        // Reuse existing failure logic to schedule retry or DLQ
        failJob(jobId);
    }

    public List<Job> listJobs(String state) throws SQLException {
        return db.getJobsByState(state);
    }

    public void retryDLQJob(String jobId) throws SQLException {
        Job job = db.getJob(jobId);
        if (job != null && "dead".equals(job.getState())) {
            db.updateJobState(jobId, "pending");
            // Reset attempts
            job.setAttempts(0);
            db.saveJob(job);
        }
    }

    public void updateJobLogPath(String jobId, String logPath) throws SQLException {
        db.updateJobLogPath(jobId, logPath);
    }

    public void setConfig(String key, String value) throws SQLException {
        db.setConfig(key, value);
    }

    public String getConfig(String key) throws SQLException {
        return db.getConfig(key);
    }
}
