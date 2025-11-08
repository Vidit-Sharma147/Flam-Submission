package com.example.queuectl;

public class Admin {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.err.println("Usage: Admin fail-set-available <JOB_ID> <DELAY_SECONDS>");
            System.exit(2);
        }
        String cmd = args[0];
        if ("fail-set-available".equals(cmd)) {
            if (args.length < 3) {
                System.err.println("Usage: Admin fail-set-available <JOB_ID> <DELAY_SECONDS>");
                System.exit(2);
            }
            String jobId = args[1];
            long delay = Long.parseLong(args[2]);
            DatabaseManager db = null;
            try {
                db = new DatabaseManager();
                // Use scheduleRetry to mark failed and set available_at (also increments attempts)
                db.scheduleRetry(jobId, delay);
                System.out.println("Marked job '" + jobId + "' as failed with delay " + delay + "s");
            } finally {
                if (db != null) try { db.close(); } catch (Exception ignored) {}
            }
            return;
        }

        System.err.println("Unknown admin command: " + cmd);
        System.exit(2);
    }
}
