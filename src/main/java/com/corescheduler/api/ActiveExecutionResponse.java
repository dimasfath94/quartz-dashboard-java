package com.corescheduler.api;

import java.time.Instant;

public class ActiveExecutionResponse {

    private final String executionId;
    private final String scheduleId;
    private final String scheduleName;
    private final String handlerType;
    private final Instant startedAt;
    private final String status;
    private final long elapsedMillis;

    public ActiveExecutionResponse(
            String executionId,
            String scheduleId,
            String scheduleName,
            String handlerType,
            Instant startedAt,
            String status,
            long elapsedMillis) {
        this.executionId = executionId;
        this.scheduleId = scheduleId;
        this.scheduleName = scheduleName;
        this.handlerType = handlerType;
        this.startedAt = startedAt;
        this.status = status;
        this.elapsedMillis = elapsedMillis;
    }

    public String getExecutionId() {
        return executionId;
    }

    public String getScheduleId() {
        return scheduleId;
    }

    public String getScheduleName() {
        return scheduleName;
    }

    public String getHandlerType() {
        return handlerType;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public String getStatus() {
        return status;
    }

    public long getElapsedMillis() {
        return elapsedMillis;
    }
}
