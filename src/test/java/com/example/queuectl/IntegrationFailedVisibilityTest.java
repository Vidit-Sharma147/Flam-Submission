package com.example.queuectl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class IntegrationFailedVisibilityTest {

    @Test
    public void testFailedVisibleAndReprocessed() throws Exception {
        DatabaseManager db = new DatabaseManager();
        QueueManager qm = new QueueManager(db);

        String id = "itest-failed-" + System.currentTimeMillis();
        // Enqueue a job that will 'fail' (we won't run a worker here)
        qm.enqueueJobFromFields(id, "exit 1", 3);

        // Schedule a retry with a deterministic 5 second delay; this will mark state='failed'
        long delaySeconds = 5;
        db.scheduleRetry(id, delaySeconds);

        // It should be visible in 'failed'
        boolean seen = db.getJobsByState("failed").stream().anyMatch(j -> id.equals(j.getId()));
        assertTrue(seen, "Job should appear in failed state after scheduleRetry");

        // Wait for the available_at to pass
        Thread.sleep((delaySeconds + 1) * 1000);

        // Now fetchPendingJob should pick the job (it will transition to processing)
        Job picked = db.fetchPendingJob();
        assertNotNull(picked, "fetchPendingJob should pick the job after available_at");
        assertEquals(id, picked.getId());

        // Clean up: mark dead
        db.updateJobState(id, "dead");
        db.close();
    }
}
