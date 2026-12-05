package com.corescheduler.api;

import java.time.Instant;
import java.util.List;

public class SchedulerStatusResponse {

    private final String status;
    private final boolean running;
    private final int currentlyExecutingJobs;
    private final List<ActiveExecutionResponse> activeExecutions;
    private final String schedulerName;
    private final String instanceId;
    private final Instant checkedAt;

    public SchedulerStatusResponse(
            String status,
            boolean running,
            int currentlyExecutingJobs,
            List<ActiveExecutionResponse> activeExecutions,
            String schedulerName,
            String instanceId,
            Instant checkedAt) {
        this.status = status;
        this.running = running;
        this.currentlyExecutingJobs = currentlyExecutingJobs;
        this.activeExecutions = activeExecutions;
        this.schedulerName = schedulerName;
        this.instanceId = instanceId;
        this.checkedAt = checkedAt;
    }

    public String getStatus() {
        return status;
    }

    public boolean isRunning() {
        return running;
    }

    public int getCurrentlyExecutingJobs() {
        return currentlyExecutingJobs;
    }

    public List<ActiveExecutionResponse> getActiveExecutions() {
        return activeExecutions;
    }

    public String getSchedulerName() {
        return schedulerName;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }
}
