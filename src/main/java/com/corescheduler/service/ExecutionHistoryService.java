package com.corescheduler.service;

import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ExecutionHistoryService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ExecutionHistoryService.class);
    private static final int QUERY_BATCH_SIZE = 500;

    private final JdbcTemplate jdbcTemplate;

    public ExecutionHistoryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void recordQueued(
            String executionId, String scheduleId, String scheduleName, String handlerType) {
        jdbcTemplate.update(
                "INSERT INTO CORE_SCHEDULER_EXECUTION "
                        + "(EXECUTION_ID, SCHEDULE_ID, SCHEDULE_NAME, HANDLER_TYPE, "
                        + "STARTED_AT_EPOCH_MILLIS, STATUS) VALUES (?, ?, ?, ?, ?, ?)",
                executionId,
                scheduleId,
                scheduleName,
                handlerType,
                Long.valueOf(System.currentTimeMillis()),
                "QUEUED");
    }

    public void recordStart(JobExecutionContext context) {
        String scheduleId = context.getMergedJobDataMap().getString("scheduleId");
        if (scheduleId == null) {
            LOGGER.warn("Cannot record Quartz execution without a schedule ID: executionId={}",
                    context.getFireInstanceId());
            return;
        }

        String executionId = executionId(context);
        long startedAt = System.currentTimeMillis();
        try {
            String requestedExecutionId =
                    context.getMergedJobDataMap().getString("requestedExecutionId");
            if (requestedExecutionId != null) {
                int updated = jdbcTemplate.update(
                        "UPDATE CORE_SCHEDULER_EXECUTION SET STARTED_AT_EPOCH_MILLIS = ?, STATUS = ? "
                                + "WHERE EXECUTION_ID = ? AND SCHEDULE_ID = ? AND STATUS IN (?, ?)",
                        Long.valueOf(startedAt),
                        "RUNNING",
                        executionId,
                        scheduleId,
                        "QUEUED",
                        "RUNNING");
                if (updated != 1) {
                    LOGGER.warn("Queued execution history row was not updated: scheduleId={}, executionId={}",
                            scheduleId, executionId);
                }
            } else {
                jdbcTemplate.update(
                        "INSERT INTO CORE_SCHEDULER_EXECUTION "
                                + "(EXECUTION_ID, SCHEDULE_ID, SCHEDULE_NAME, HANDLER_TYPE, "
                                + "STARTED_AT_EPOCH_MILLIS, STATUS) VALUES (?, ?, ?, ?, ?, ?)",
                        executionId,
                        scheduleId,
                        context.getMergedJobDataMap().getString("name"),
                        context.getMergedJobDataMap().getString("handlerType"),
                        Long.valueOf(startedAt),
                        "RUNNING");
            }
        } catch (DataAccessException exception) {
            LOGGER.error("Unable to record start of schedule execution: scheduleId={}, executionId={}",
                    scheduleId, executionId, exception);
        }
    }

    public void recordTriggerFailure(String executionId, String scheduleId, Exception exception) {
        long finishedAt = System.currentTimeMillis();
        int updated = jdbcTemplate.update(
                "UPDATE CORE_SCHEDULER_EXECUTION SET FINISHED_AT_EPOCH_MILLIS = ?, "
                        + "DURATION_MILLIS = ?, STATUS = ?, ERROR_MESSAGE = ? "
                        + "WHERE EXECUTION_ID = ? AND SCHEDULE_ID = ?",
                Long.valueOf(finishedAt),
                Long.valueOf(0L),
                "FAILED",
                errorMessage(exception),
                executionId,
                scheduleId);
        if (updated != 1) {
            LOGGER.warn("Unable to mark rejected execution request as failed: scheduleId={}, executionId={}",
                    scheduleId, executionId);
        }
    }

    public void recordCompletion(JobExecutionContext context, JobExecutionException executionException) {
        String scheduleId = context.getMergedJobDataMap().getString("scheduleId");
        if (scheduleId == null) {
            return;
        }

        long finishedAt = System.currentTimeMillis();
        String status = executionException == null ? "SUCCEEDED" : "FAILED";
        String errorMessage = errorMessage(executionException);
        String executionId = executionId(context);
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE CORE_SCHEDULER_EXECUTION SET FINISHED_AT_EPOCH_MILLIS = ?, "
                            + "DURATION_MILLIS = ?, STATUS = ?, ERROR_MESSAGE = ? "
                            + "WHERE EXECUTION_ID = ? AND SCHEDULE_ID = ?",
                    Long.valueOf(finishedAt),
                    Long.valueOf(Math.max(0L, context.getJobRunTime())),
                    status,
                    errorMessage,
                    executionId,
                    scheduleId);
            if (updated != 1) {
                LOGGER.warn("Quartz execution history row was not updated: scheduleId={}, executionId={}",
                        scheduleId, executionId);
            }
        } catch (DataAccessException exception) {
            LOGGER.error("Unable to record completion of schedule execution: scheduleId={}, executionId={}",
                    scheduleId, executionId, exception);
        }
    }

    public List<ActiveExecution> findActiveExecutions() {
        final long checkedAt = System.currentTimeMillis();
        return jdbcTemplate.query(
                "SELECT EXECUTION_ID, SCHEDULE_ID, SCHEDULE_NAME, HANDLER_TYPE, "
                        + "STARTED_AT_EPOCH_MILLIS, STATUS FROM CORE_SCHEDULER_EXECUTION "
                        + "WHERE STATUS = ? ORDER BY STARTED_AT_EPOCH_MILLIS, EXECUTION_ID",
                (resultSet, rowNumber) -> {
                    long startedAt = resultSet.getLong("STARTED_AT_EPOCH_MILLIS");
                    return new ActiveExecution(
                            resultSet.getString("EXECUTION_ID"),
                            resultSet.getString("SCHEDULE_ID"),
                            resultSet.getString("SCHEDULE_NAME"),
                            resultSet.getString("HANDLER_TYPE"),
                            Instant.ofEpochMilli(startedAt),
                            resultSet.getString("STATUS"),
                            Math.max(0L, checkedAt - startedAt));
                },
                "RUNNING");
    }

    private String executionId(JobExecutionContext context) {
        String requestedExecutionId =
                context.getMergedJobDataMap().getString("requestedExecutionId");
        return requestedExecutionId == null ? context.getFireInstanceId() : requestedExecutionId;
    }

    public Map<String, Summary> findLatestByScheduleIds(List<String> scheduleIds) {
        Map<String, Summary> summaries = new HashMap<String, Summary>();
        for (int offset = 0; offset < scheduleIds.size(); offset += QUERY_BATCH_SIZE) {
            int end = Math.min(offset + QUERY_BATCH_SIZE, scheduleIds.size());
            List<String> batch = new ArrayList<String>(scheduleIds.subList(offset, end));
            StringBuilder placeholders = new StringBuilder();
            for (int index = 0; index < batch.size(); index++) {
                if (index > 0) {
                    placeholders.append(',');
                }
                placeholders.append('?');
            }
            String query = "SELECT SCHEDULE_ID, STARTED_AT_EPOCH_MILLIS, "
                    + "DURATION_MILLIS, STATUS FROM ("
                    + "SELECT SCHEDULE_ID, STARTED_AT_EPOCH_MILLIS, DURATION_MILLIS, STATUS, "
                    + "ROW_NUMBER() OVER (PARTITION BY SCHEDULE_ID ORDER BY "
                    + "STARTED_AT_EPOCH_MILLIS DESC, EXECUTION_ID DESC) AS ROW_NUM "
                    + "FROM CORE_SCHEDULER_EXECUTION WHERE STATUS <> 'QUEUED' AND SCHEDULE_ID IN ("
                    + placeholders + ")) RANKED_EXECUTIONS WHERE ROW_NUM = 1";
            jdbcTemplate.query(query, batch.toArray(), resultSet -> {
                Summary summary = mapSummary(resultSet);
                summaries.put(summary.getScheduleId(), summary);
            });
        }
        return summaries;
    }

    private Summary mapSummary(ResultSet resultSet) throws SQLException {
        long duration = resultSet.getLong("DURATION_MILLIS");
        Long durationMillis = resultSet.wasNull() ? null : Long.valueOf(duration);
        return new Summary(
                resultSet.getString("SCHEDULE_ID"),
                Instant.ofEpochMilli(resultSet.getLong("STARTED_AT_EPOCH_MILLIS")),
                durationMillis,
                resultSet.getString("STATUS"));
    }

    private String errorMessage(Throwable exception) {
        if (exception == null) {
            return null;
        }
        String message = exception.getMessage();
        if (message == null) {
            message = exception.getClass().getSimpleName();
        }
        return message.length() <= 2000 ? message : message.substring(0, 2000);
    }

    public static final class Summary {

        private final String scheduleId;
        private final Instant startedAt;
        private final Long durationMillis;
        private final String status;

        private Summary(String scheduleId, Instant startedAt, Long durationMillis, String status) {
            this.scheduleId = scheduleId;
            this.startedAt = startedAt;
            this.durationMillis = durationMillis;
            this.status = status;
        }

        public String getScheduleId() {
            return scheduleId;
        }

        public Instant getStartedAt() {
            return startedAt;
        }

        public Long getDurationMillis() {
            return durationMillis;
        }

        public String getStatus() {
            return status;
        }
    }

    public static final class ActiveExecution {

        private final String executionId;
        private final String scheduleId;
        private final String scheduleName;
        private final String handlerType;
        private final Instant startedAt;
        private final String status;
        private final long elapsedMillis;

        private ActiveExecution(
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
}
