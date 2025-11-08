package com.example.queuectl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class IntegrationTimeoutTest {
    private DatabaseManager db;
    private QueueManager qm;
    private WorkerManager wm;

    private boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");

    @BeforeEach
    public void setup() throws Exception {
        File dbFile = new File("queuectl.db");
        if (dbFile.exists()) dbFile.delete();
        db = new DatabaseManager();
        qm = new QueueManager(db);
        wm = new WorkerManager(qm);
        // make backoff base small so retries happen quickly
        qm.setConfig("backoff_base", "1");
    }

    @AfterEach
    public void tearDown() throws Exception {
        try { wm.stopWorkers(); } catch (Exception ignored) {}
        try { db.close(); } catch (Exception ignored) {}
    }

    @Test
    public void jobTimesOutAndIsRetriedThenDead() throws Exception {
        String id = "itest-timeout-" + Instant.now().toEpochMilli();
        String cmd;
        if (isWindows) {
            // Use PowerShell Start-Sleep to block
            cmd = "powershell -Command \"Start-Sleep -s 5; exit 0\"";
        } else {
            cmd = "sleep 5";
        }

        // Enqueue with maxRetries=2 so it will be retried once then go dead
        qm.enqueueJobFromFields(id, cmd, 2);

        // Set a short timeout so the job is killed by the worker
        com.example.queuectl.Job job = db.getJob(id);
        assertNotNull(job);
        job.setTimeoutSeconds(1);
        db.saveJob(job);

        wm.startWorkers(1);

        // Wait for the jobs_timed_out metric to increment
        boolean timedOutSeen = false;
        for (int i = 0; i < 20; i++) {
            Thread.sleep(1000);
            int count = db.getMetric("jobs_timed_out");
            if (count > 0) { timedOutSeen = true; break; }
        }
        assertTrue(timedOutSeen, "jobs_timed_out should be incremented when job exceeds timeout");

        // Wait for job to move to dead after retries
        boolean dead = false;
        for (int i = 0; i < 30; i++) {
            Thread.sleep(1000);
            List<Job> deadJobs = db.getJobsByState("dead");
            if (deadJobs.stream().anyMatch(j -> id.equals(j.getId()))) { dead = true; break; }
        }
        assertTrue(dead, "Timed-out job should be retried and eventually go to dead");
    }
}
