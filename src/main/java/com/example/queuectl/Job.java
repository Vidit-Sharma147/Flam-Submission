package com.example.queuectl;

import java.time.Instant;

public class Job {
    private String id;
    private String command;
    private String state; // pending, processing, completed, failed, dead
    private int attempts;
    private int maxRetries;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant availableAt;
    private Instant startedAt;
    private String logPath;
    private int priority = 0;
    private Integer timeoutSeconds; // null = no timeout

    // Constructors, getters, setters
    public Job() {}

    public Job(String id, String command, int maxRetries) {
        this.id = id;
        this.command = command;
        this.state = "pending";
        this.attempts = 0;
        this.maxRetries = maxRetries;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    // Getters and setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getCommand() { return command; }
    public void setCommand(String command) { this.command = command; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; this.updatedAt = Instant.now(); }

    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; this.updatedAt = Instant.now(); }

    public int getMaxRetries() { return maxRetries; }
    public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public Instant getAvailableAt() { return availableAt; }
    public void setAvailableAt(Instant availableAt) { this.availableAt = availableAt; }

    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }

    public String getLogPath() { return logPath; }
    public void setLogPath(String logPath) { this.logPath = logPath; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }

    public Integer getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(Integer timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }

    @Override
    public String toString() {
        return "Job{" +
                "id='" + id + '\'' +
                ", command='" + command + '\'' +
                ", state='" + state + '\'' +
                ", attempts=" + attempts +
                ", maxRetries=" + maxRetries +
                ", createdAt=" + createdAt +
                ", updatedAt=" + updatedAt +
                ", logPath='" + logPath + '\'' +
                ", priority=" + priority +
                ", timeoutSeconds=" + timeoutSeconds +
                ", startedAt=" + startedAt +
                '}';
    }
}
