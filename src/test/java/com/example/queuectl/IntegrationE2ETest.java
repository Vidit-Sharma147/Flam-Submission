package com.example.queuectl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class IntegrationE2ETest {
    private DatabaseManager db;
    private QueueManager qm;
    private WorkerManager wm;

    private boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");

    @BeforeEach
    public void setup() throws Exception {
        // start with a clean DB for tests
        File dbFile = new File("queuectl.db");
        if (dbFile.exists()) dbFile.delete();
        db = new DatabaseManager();
        qm = new QueueManager(db);
        wm = new WorkerManager(qm);
        // make backoff base small for faster tests
        qm.setConfig("backoff_base", "2");
    }

    @AfterEach
    public void tearDown() throws Exception {
        try { wm.stopWorkers(); } catch (Exception ignored) {}
        try { db.close(); } catch (Exception ignored) {}
        // leave DB file for inspection if needed
    }

    private String successCmd() {
        return isWindows ? "exit 0" : "true";
    }

    private String failCmd() {
        return isWindows ? "exit 1" : "false";
    }

    @Test
    public void basicJobCompletes() throws Exception {
        String id = "e2e-ok-" + Instant.now().toEpochMilli();
        qm.enqueueJobFromFields(id, successCmd(), 1);
        wm.startWorkers(1);

        // wait up to 10s for completion
        boolean completed = false;
        for (int i = 0; i < 10; i++) {
            Thread.sleep(1000);
            List<Job> done = db.getJobsByState("completed");
            if (done.stream().anyMatch(j -> id.equals(j.getId()))) { completed = true; break; }
        }
        assertTrue(completed, "Job should complete");
    }

    @Test
    public void failingJobRetriesAndDLQ() throws Exception {
        // set small base so backoff isn't huge
        qm.setConfig("backoff_base", "1");
        String id = "e2e-fail-" + Instant.now().toEpochMilli();
        qm.enqueueJobFromFields(id, failCmd(), 2);
        wm.startWorkers(1);

        // wait up to 20s for job to become dead
        boolean dead = false;
        for (int i = 0; i < 20; i++) {
            Thread.sleep(1000);
            List<Job> deadJobs = db.getJobsByState("dead");
            if (deadJobs.stream().anyMatch(j -> id.equals(j.getId()))) { dead = true; break; }
        }
        assertTrue(dead, "Failed job should move to dead after retries");
    }

    @Test
    public void multipleWorkersNoOverlap() throws Exception {
        int n = 6;
        for (int i = 0; i < n; i++) {
            qm.enqueueJobFromFields("multi-" + i, successCmd(), 1);
        }
        wm.startWorkers(3);

        // wait up to 15s for all to complete
        boolean allDone = false;
        for (int t = 0; t < 15; t++) {
            Thread.sleep(1000);
            List<Job> done = db.getJobsByState("completed");
            if (done.size() >= n) { allDone = true; break; }
        }
        assertTrue(allDone, "All jobs should be completed by multiple workers");

        // ensure no job has attempts > 1
        List<Job> completed = db.getJobsByState("completed");
        for (Job j : completed) {
            assertTrue(j.getAttempts() <= 1, "Job " + j.getId() + " should not have been retried");
        }
    }

    @Test
    public void invalidCommandFailsGracefully() throws Exception {
        String id = "e2e-bad-" + Instant.now().toEpochMilli();
        qm.enqueueJobFromFields(id, "no_such_command_12345", 2);
        wm.startWorkers(1);

        // wait for it to become dead
        boolean dead = false;
        for (int i = 0; i < 30; i++) {
            Thread.sleep(1000);
            if (db.getJobsByState("dead").stream().anyMatch(j -> id.equals(j.getId()))) { dead = true; break; }
        }
        assertTrue(dead, "Invalid command should eventually move to dead");
    }

    @Test
    public void jobSurvivesRestart() throws Exception {
        String id = "e2e-survive-" + Instant.now().toEpochMilli();
        qm.enqueueJobFromFields(id, successCmd(), 1);
        // stop managers and reopen (simulate restart)
        wm.stopWorkers();
        db.close();

        // new instances
        DatabaseManager db2 = new DatabaseManager();
        QueueManager qm2 = new QueueManager(db2);
        WorkerManager wm2 = new WorkerManager(qm2);
        wm2.startWorkers(1);

        boolean completed = false;
        for (int i = 0; i < 10; i++) {
            Thread.sleep(1000);
            if (db2.getJobsByState("completed").stream().anyMatch(j -> id.equals(j.getId()))) { completed = true; break; }
        }
        try { wm2.stopWorkers(); } catch (Exception ignored) {}
        try { db2.close(); } catch (Exception ignored) {}
        assertTrue(completed, "Job should survive restart and be processed");
    }
}
