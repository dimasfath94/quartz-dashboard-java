package com.corescheduler.service;

import com.corescheduler.api.ScheduleRequest;
import com.corescheduler.api.ScheduleResponse;
import com.corescheduler.api.JobRequest;
import com.corescheduler.api.JobResponse;
import com.corescheduler.api.TriggerRequest;
import com.corescheduler.api.TriggerResponse;
import com.corescheduler.config.runtime.RuntimeSettings;
import com.corescheduler.config.runtime.RuntimeSettingsService;
import com.corescheduler.domain.MisfirePolicy;
import com.corescheduler.domain.ScheduleType;
import com.corescheduler.jobs.JobCredentialService;
import com.corescheduler.jobs.JobHandlerRegistry;
import com.corescheduler.jobs.RegisteredJob;
import com.corescheduler.service.ExecutionHistoryService.Summary;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.quartz.Calendar;
import org.quartz.CronExpression;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.Trigger.TriggerState;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.impl.calendar.HolidayCalendar;
import org.quartz.impl.calendar.WeeklyCalendar;
import org.quartz.impl.matchers.GroupMatcher;
import org.quartz.spi.OperableTrigger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

@Service
public class ScheduleService {

    private static final String JOB_GROUP = "SCHEDULES";
    private static final String TRIGGER_GROUP = "SCHEDULE_TRIGGERS";
    private static final long MAX_INTERVAL_MILLIS = 31536000000L;
    private static final int MAX_REPEAT_COUNT = 1000000;

    private final Scheduler scheduler;
    private final JobHandlerRegistry jobHandlerRegistry;
    private final ObjectMapper objectMapper;
    private final RuntimeSettingsService runtimeSettingsService;
    private final ExecutionHistoryService executionHistoryService;
    private final JobCredentialService jobCredentialService;
    private final boolean executorsRequireLogin;

    public ScheduleService(
            Scheduler scheduler,
            JobHandlerRegistry jobHandlerRegistry,
            ObjectMapper objectMapper,
            RuntimeSettingsService runtimeSettingsService,
            ExecutionHistoryService executionHistoryService,
            JobCredentialService jobCredentialService,
            @Value("${core-scheduler.executors.require-login:true}") boolean executorsRequireLogin) {
        this.scheduler = scheduler;
        this.jobHandlerRegistry = jobHandlerRegistry;
        this.objectMapper = objectMapper;
        this.runtimeSettingsService = runtimeSettingsService;
        this.executionHistoryService = executionHistoryService;
        this.jobCredentialService = jobCredentialService;
        this.executorsRequireLogin = executorsRequireLogin;
    }

    public ScheduleResponse create(ScheduleRequest request) throws SchedulerException {
        if (request == null) {
            throw new IllegalArgumentException("Schedule request is required");
        }
        Map<String, String> credentials = jobCredentialService.extractAndRemove(request.getParameters());
        validateCredentials(request.getJobType(), credentials, request.getParameters());
        applyRuntimeDefaults(request);
        validate(request);
        String id = UUID.randomUUID().toString();
        JobDetail job = buildJob(id, request);
        TriggerRequest triggerRequest = toTriggerRequest(request);
        Trigger trigger = buildTrigger(id, job.getKey(), triggerRequest);
        String calendarName = calendarName(id);
        Calendar calendar = requiresCalendar(triggerRequest) ? buildCalendar(triggerRequest) : null;
        validateFirstFireTime(trigger, calendar);
        boolean calendarAdded = false;

        try {
            if (calendar != null) {
                scheduler.addCalendar(calendarName, calendar, false, true);
                calendarAdded = true;
            }
            scheduler.scheduleJob(job, trigger);
            jobCredentialService.saveIfPresent(id, credentials);
        } catch (SchedulerException | RuntimeException exception) {
            try {
                scheduler.deleteJob(job.getKey());
            } catch (SchedulerException cleanupException) {
                exception.addSuppressed(cleanupException);
            }
            if (calendarAdded) {
                try {
                    scheduler.deleteCalendar(calendarName);
                } catch (SchedulerException cleanupException) {
                    exception.addSuppressed(cleanupException);
                }
            }
            try {
                jobCredentialService.delete(id);
            } catch (RuntimeException cleanupException) {
                exception.addSuppressed(cleanupException);
            }
            throw exception;
        }

        return get(id);
    }

    public JobResponse createJob(JobRequest request) throws SchedulerException {
        if (request == null) {
            throw new IllegalArgumentException("Job request is required");
        }
        if (request.getParameters() == null) {
            throw new IllegalArgumentException("Parameters must not be null");
        }
        Map<String, String> credentials = jobCredentialService.extractAndRemove(request.getParameters());
        validateCredentials(request.getJobType(), credentials, request.getParameters());
        validateJobConfiguration(request.getJobType(), request.getParameters());
        String id = UUID.randomUUID().toString();
        JobDetail job = buildJob(id, request);
        try {
            scheduler.addJob(job, false);
            jobCredentialService.saveIfPresent(id, credentials);
        } catch (SchedulerException | RuntimeException exception) {
            try {
                scheduler.deleteJob(job.getKey());
            } catch (SchedulerException cleanupException) {
                exception.addSuppressed(cleanupException);
            }
            try {
                jobCredentialService.delete(id);
            } catch (RuntimeException cleanupException) {
                exception.addSuppressed(cleanupException);
            }
            throw exception;
        }
        return getJob(id);
    }

    public JobResponse updateJob(String id, JobRequest request) throws SchedulerException {
        if (request == null) {
            throw new IllegalArgumentException("Job request is required");
        }
        if (request.getParameters() == null) {
            throw new IllegalArgumentException("Parameters must not be null");
        }
        Map<String, String> credentials = jobCredentialService.extractAndRemove(request.getParameters());
        validateJobConfiguration(request.getJobType(), request.getParameters());
        JobDetail existingJob = requireJob(id);
        Map<String, String> effectiveCredentials = jobCredentialService.mergeForUpdate(id, credentials);
        validateCredentials(request.getJobType(), effectiveCredentials, request.getParameters());

        JobDataMap data = new JobDataMap(existingJob.getJobDataMap());
        data.put("name", request.getName());
        data.put("groupName", request.getGroupName());
        data.put("jobType", request.getJobType());
        data.put("handlerType", request.getJobType());
        try {
            data.put("parametersJson", objectMapper.writeValueAsString(request.getParameters()));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Job parameters could not be serialized", exception);
        }
        JobDetail updatedJob = JobBuilder.newJob(RegisteredJob.class)
                .withIdentity(existingJob.getKey())
                .withDescription(request.getName())
                .usingJobData(data)
                .storeDurably()
                .requestRecovery(true)
                .build();
        scheduler.addJob(updatedJob, true);
        jobCredentialService.saveIfPresent(id, effectiveCredentials);
        return getJob(id);
    }

    public JobResponse getJob(String id) throws SchedulerException {
        return toJobResponse(get(id));
    }

    public JobResponse pauseJob(String id) throws SchedulerException {
        return toJobResponse(pause(id));
    }

    public JobResponse resumeJob(String id) throws SchedulerException {
        return toJobResponse(resume(id));
    }

    public List<JobResponse> listJobs() throws SchedulerException {
        List<ScheduleResponse> schedules = list();
        List<JobResponse> jobs = new ArrayList<JobResponse>(schedules.size());
        for (ScheduleResponse schedule : schedules) {
            jobs.add(toJobResponse(schedule));
        }
        return jobs;
    }

    public ScheduleResponse update(String id, ScheduleRequest request) throws SchedulerException {
        if (request == null) {
            throw new IllegalArgumentException("Schedule request is required");
        }
        Map<String, String> credentials = jobCredentialService.extractAndRemove(request.getParameters());
        applyRuntimeDefaults(request);
        validate(request);
        JobKey jobKey = jobKey(id);
        JobDetail existingJob = scheduler.getJobDetail(jobKey);
        if (existingJob == null) {
            throw new ScheduleNotFoundException(id);
        }
        Map<String, String> effectiveCredentials = jobCredentialService.mergeForUpdate(id, credentials);
        validateCredentials(request.getJobType(), effectiveCredentials, request.getParameters());

        JobDetail updatedJob = buildJob(id, request);
        List<? extends Trigger> existingTriggers = persistentTriggers(jobKey);
        Trigger legacyPrimaryTrigger = scheduler.getTrigger(triggerKey(id));
        TriggerKey primaryTriggerKey = legacyPrimaryTrigger != null
                && !isManualExecutionTrigger(legacyPrimaryTrigger)
                ? legacyPrimaryTrigger.getKey()
                : existingTriggers.isEmpty() ? triggerKey(id) : existingTriggers.get(0).getKey();
        TriggerRequest triggerRequest = toTriggerRequest(request);
        Trigger updatedTrigger = buildTrigger(primaryTriggerKey.getName(), jobKey, triggerRequest);
        String calendarName = calendarName(primaryTriggerKey.getName());
        boolean calendarRequired = requiresCalendar(triggerRequest);
        Calendar calendar = calendarRequired ? buildCalendar(triggerRequest) : null;
        validateFirstFireTime(updatedTrigger, calendar);
        TriggerState oldTriggerState = scheduler.getTriggerState(primaryTriggerKey);
        if (calendar != null) {
            scheduler.addCalendar(calendarName, calendar, true, true);
        }

        scheduler.addJob(updatedJob, true);
        Date nextFireTime = scheduler.rescheduleJob(primaryTriggerKey, updatedTrigger);
        if (nextFireTime == null) {
            scheduler.scheduleJob(updatedTrigger);
        }
        if (oldTriggerState == TriggerState.PAUSED) {
            scheduler.pauseTrigger(primaryTriggerKey);
        }
        if (!calendarRequired) {
            scheduler.deleteCalendar(calendarName);
        }
        jobCredentialService.saveIfPresent(id, effectiveCredentials);

        return get(id);
    }

    public ScheduleResponse get(String id) throws SchedulerException {
        JobDetail job = requireJob(id);
        List<? extends Trigger> triggers = persistentTriggers(job.getKey());
        return toResponse(job, triggers,
                executionHistoryService.findLatestByScheduleIds(Collections.singletonList(id)).get(id));
    }

    public List<ScheduleResponse> list() throws SchedulerException {
        List<JobKey> jobKeys = new ArrayList<JobKey>(
                scheduler.getJobKeys(GroupMatcher.jobGroupEquals(JOB_GROUP)));
        Collections.sort(jobKeys);

        List<String> scheduleIds = new ArrayList<String>(jobKeys.size());
        for (JobKey jobKey : jobKeys) {
            scheduleIds.add(scheduler.getJobDetail(jobKey).getJobDataMap().getString("scheduleId"));
        }
        Map<String, Summary> latestExecutions =
                executionHistoryService.findLatestByScheduleIds(scheduleIds);

        List<ScheduleResponse> schedules = new ArrayList<ScheduleResponse>();
        for (JobKey jobKey : jobKeys) {
            JobDetail job = scheduler.getJobDetail(jobKey);
            List<? extends Trigger> triggers = persistentTriggers(jobKey);
            String scheduleId = job.getJobDataMap().getString("scheduleId");
            schedules.add(toResponse(job, triggers, latestExecutions.get(scheduleId)));
        }
        return schedules;
    }

    public ScheduleResponse pause(String id) throws SchedulerException {
        JobKey jobKey = requireJob(id).getKey();
        scheduler.pauseJob(jobKey);
        return get(id);
    }

    public ScheduleResponse resume(String id) throws SchedulerException {
        JobKey jobKey = requireJob(id).getKey();
        scheduler.resumeJob(jobKey);
        return get(id);
    }

    public void triggerNow(String id) throws SchedulerException {
        JobDetail job = requireJob(id);
        JobDataMap jobData = job.getJobDataMap();
        String executionId = UUID.randomUUID().toString();
        executionHistoryService.recordQueued(
                executionId,
                id,
                jobData.getString("name"),
                jobData.getString("handlerType"));
        JobDataMap triggerData = new JobDataMap();
        triggerData.put("requestedExecutionId", executionId);
        try {
            scheduler.triggerJob(job.getKey(), triggerData);
        } catch (SchedulerException | RuntimeException exception) {
            try {
                executionHistoryService.recordTriggerFailure(executionId, id, exception);
            } catch (RuntimeException historyException) {
                exception.addSuppressed(historyException);
            }
            throw exception;
        }
    }

    public List<TriggerResponse> listTriggers(String jobId) throws SchedulerException {
        JobDetail job = requireJob(jobId);
        List<? extends Trigger> triggers = persistentTriggers(job.getKey());
        List<TriggerResponse> responses = new ArrayList<TriggerResponse>(triggers.size());
        for (Trigger trigger : triggers) {
            responses.add(toTriggerResponse(trigger, job.getJobDataMap()));
        }
        return responses;
    }

    public TriggerResponse addTrigger(String jobId, TriggerRequest request) throws SchedulerException {
        JobDetail job = requireJob(jobId);
        applyRuntimeDefaults(request);
        validateTrigger(request);
        String id = UUID.randomUUID().toString();
        Trigger trigger = buildTrigger(id, job.getKey(), request);
        String calendarName = calendarName(id);
        Calendar calendar = requiresCalendar(request) ? buildCalendar(request) : null;
        validateFirstFireTime(trigger, calendar);
        boolean calendarAdded = false;
        try {
            if (calendar != null) {
                scheduler.addCalendar(calendarName, calendar, false, true);
                calendarAdded = true;
            }
            scheduler.scheduleJob(trigger);
        } catch (SchedulerException | RuntimeException exception) {
            if (calendarAdded) {
                try {
                    scheduler.deleteCalendar(calendarName);
                } catch (SchedulerException cleanupException) {
                    exception.addSuppressed(cleanupException);
                }
            }
            throw exception;
        }
        return toTriggerResponse(scheduler.getTrigger(trigger.getKey()), job.getJobDataMap());
    }

    public TriggerResponse updateTrigger(String jobId, String triggerId, TriggerRequest request)
            throws SchedulerException {
        JobDetail job = requireJob(jobId);
        Trigger existing = requireTrigger(job, triggerId);
        applyRuntimeDefaults(request);
        validateTrigger(request);
        TriggerRequest triggerRequest = request;
        Trigger updated = buildTrigger(triggerId, job.getKey(), triggerRequest);
        String calendarName = calendarName(triggerId);
        boolean calendarRequired = requiresCalendar(triggerRequest);
        Calendar calendar = calendarRequired ? buildCalendar(triggerRequest) : null;
        validateFirstFireTime(updated, calendar);
        TriggerState oldState = scheduler.getTriggerState(existing.getKey());
        if (calendar != null) {
            scheduler.addCalendar(calendarName, calendar, true, true);
        }
        Date nextFireTime = scheduler.rescheduleJob(existing.getKey(), updated);
        if (nextFireTime == null) {
            throw new ScheduleNotFoundException(triggerId);
        }
        if (oldState == TriggerState.PAUSED) {
            scheduler.pauseTrigger(existing.getKey());
        }
        if (!calendarRequired) {
            scheduler.deleteCalendar(calendarName);
        }
        return toTriggerResponse(scheduler.getTrigger(existing.getKey()), job.getJobDataMap());
    }

    public TriggerResponse pauseTrigger(String jobId, String triggerId) throws SchedulerException {
        JobDetail job = requireJob(jobId);
        Trigger trigger = requireTrigger(job, triggerId);
        scheduler.pauseTrigger(trigger.getKey());
        return toTriggerResponse(scheduler.getTrigger(trigger.getKey()), job.getJobDataMap());
    }

    public TriggerResponse resumeTrigger(String jobId, String triggerId) throws SchedulerException {
        JobDetail job = requireJob(jobId);
        Trigger trigger = requireTrigger(job, triggerId);
        scheduler.resumeTrigger(trigger.getKey());
        return toTriggerResponse(scheduler.getTrigger(trigger.getKey()), job.getJobDataMap());
    }

    public void deleteTrigger(String jobId, String triggerId) throws SchedulerException {
        JobDetail job = requireJob(jobId);
        Trigger trigger = requireTrigger(job, triggerId);
        if (!scheduler.unscheduleJob(trigger.getKey())) {
            throw new ScheduleNotFoundException(triggerId);
        }
        scheduler.deleteCalendar(calendarName(triggerId));
    }

    public void delete(String id) throws SchedulerException {
        JobDetail job = requireJob(id);
        List<? extends Trigger> triggers = scheduler.getTriggersOfJob(job.getKey());
        if (!scheduler.deleteJob(job.getKey())) {
            throw new ScheduleNotFoundException(id);
        }
        jobCredentialService.delete(id);
        for (Trigger trigger : triggers) {
            scheduler.deleteCalendar(calendarName(trigger.getKey().getName()));
        }
        scheduler.deleteCalendar(calendarName(id));
    }

    private void validate(ScheduleRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Schedule request is required");
        }
        validateJobConfiguration(request.getJobType(), request.getParameters());
        validateTrigger(toTriggerRequest(request));
    }

    private void validateJobConfiguration(String jobType, Map<String, Object> parameters) {
        if (jobType == null || !jobHandlerRegistry.supports(jobType)) {
            throw new IllegalArgumentException("Unsupported job type: " + jobType);
        }
        if (parameters == null) {
            throw new IllegalArgumentException("Parameters must not be null");
        }
        if (executorsRequireLogin && !"log".equals(jobType)
                && !runtimeSettingsService.isLoginRequired()) {
            throw new IllegalArgumentException(
                    "Enable required login in Runtime Settings before creating integration jobs");
        }
        jobHandlerRegistry.getRequired(jobType).validate(parameters);
    }

    private void validateTrigger(TriggerRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Trigger request is required");
        }
        if (request.getType() == null) {
            throw new IllegalArgumentException("Schedule type is required");
        }
        if (request.getMisfirePolicy() == null) {
            throw new IllegalArgumentException("Misfire policy is required");
        }
        if (request.getExcludedDates() == null) {
            throw new IllegalArgumentException("Excluded dates must not be null");
        }
        String timeZoneId = request.getTimeZoneId() == null ? "UTC" : request.getTimeZoneId();
        try {
            ZoneId.of(timeZoneId);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid time zone: " + timeZoneId, exception);
        }

        if (request.getExcludedDates().size() > 500) {
            throw new IllegalArgumentException("At most 500 excluded dates are allowed");
        }
        if (request.getExcludedDates().contains(null)) {
            throw new IllegalArgumentException("Excluded dates must not contain null");
        }

        if (request.getType() == ScheduleType.CRON) {
            if (request.getCronExpression() == null
                    || !CronExpression.isValidExpression(request.getCronExpression())) {
                throw new IllegalArgumentException("A valid Quartz cron expression is required");
            }
        } else if (request.getType() == ScheduleType.SIMPLE) {
            validateRepeatSettings(request);
        } else if (request.getType() == ScheduleType.ONCE) {
            if (request.getStartAt() == null) {
                throw new IllegalArgumentException("A start time is required for a one-time schedule");
            }
            if (request.getStartAt().toInstant().isBefore(Instant.now())) {
                throw new IllegalArgumentException("The one-time start time must be in the future");
            }
        }
    }

    private void validateCredentials(
            String jobType, Map<String, String> credentials, Map<String, Object> parameters) {
        boolean hasUsername = credentials.containsKey("username");
        boolean hasPassword = credentials.containsKey("password");
        boolean hasToken = credentials.containsKey("token");
        boolean hasApiKey = credentials.containsKey("apiKey");
        if ("http".equals(jobType)) {
            int authenticationMethods = (hasToken ? 1 : 0)
                    + (hasUsername || hasPassword ? 1 : 0)
                    + (hasApiKey ? 1 : 0);
            if (authenticationMethods > 1) {
                throw new IllegalArgumentException(
                        "Use only one HTTP authentication method: Bearer, Basic, or API key");
            }
            if (!hasToken && hasPassword && !hasUsername) {
                throw new IllegalArgumentException("HTTP basic authentication requires a username");
            }
            if (parameters.containsKey("apiKeyHeader") && !hasApiKey) {
                throw new IllegalArgumentException("apiKeyHeader requires credentials.apiKey");
            }
            return;
        }
        if ("jdbc".equals(jobType)) {
            if (hasToken || hasApiKey || (hasPassword && !hasUsername)) {
                throw new IllegalArgumentException("JDBC credentials require a username");
            }
            return;
        }
        if (!credentials.isEmpty()) {
            throw new IllegalArgumentException(
                    "Credentials are supported only by HTTP and JDBC jobs");
        }
    }

    private void applyRuntimeDefaults(ScheduleRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Schedule request is required");
        }
        TriggerRequest triggerRequest = toTriggerRequest(request);
        applyRuntimeDefaults(triggerRequest);
        request.setTimeZoneId(triggerRequest.getTimeZoneId());
        request.setMisfirePolicy(triggerRequest.getMisfirePolicy());
    }

    private void applyRuntimeDefaults(TriggerRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Trigger request is required");
        }
        RuntimeSettings settings = runtimeSettingsService.getSettings();
        if (request.getTimeZoneId() == null || request.getTimeZoneId().trim().isEmpty()) {
            request.setTimeZoneId(settings.getDefaultTimeZone());
        }
        if (request.getMisfirePolicy() == null) {
            request.setMisfirePolicy(MisfirePolicy.valueOf(settings.getDefaultMisfirePolicy()));
        }
    }

    private void validateRepeatSettings(TriggerRequest request) {
        Long intervalMillis = request.getIntervalMillis();
        if (intervalMillis == null || intervalMillis.longValue() <= 0
                || intervalMillis.longValue() > MAX_INTERVAL_MILLIS) {
            throw new IllegalArgumentException("Interval must be between 1 ms and 365 days");
        }
        Integer repeatCount = request.getRepeatCount();
        if (!request.isRepeatForever() && (repeatCount == null || repeatCount.intValue() < 0
                || repeatCount.intValue() > MAX_REPEAT_COUNT)) {
            throw new IllegalArgumentException("Repeat count must be between 0 and 1000000");
        }
    }

    private JobDetail buildJob(String id, ScheduleRequest request) throws SchedulerException {
        JobDataMap data = new JobDataMap();
        data.put("scheduleId", id);
        data.put("name", request.getName());
        data.put("groupName", request.getGroupName());
        data.put("jobType", request.getJobType());
        data.put("handlerType", request.getJobType());
        data.put("type", request.getType().name());
        data.put("cronExpression", valueOrEmpty(request.getCronExpression()));
        data.put("timeZoneId", valueOrDefault(request.getTimeZoneId(), "UTC"));
        data.put("intervalMillis", request.getIntervalMillis() == null
                ? "" : request.getIntervalMillis().toString());
        data.put("repeatCount", request.isRepeatForever()
                ? "-1" : (request.getRepeatCount() == null ? "0" : request.getRepeatCount().toString()));
        data.put("repeatForever", Boolean.toString(request.isRepeatForever()));
        data.put("misfirePolicy", request.getMisfirePolicy().name());
        data.put("startAtEpochMillis", request.getStartAt() == null
                ? "" : Long.toString(request.getStartAt().toInstant().toEpochMilli()));
        data.put("excludeWeekends", Boolean.toString(request.isExcludeWeekends()));
        data.put("excludedDates", joinDates(request.getExcludedDates()));
        try {
            data.put("parametersJson", objectMapper.writeValueAsString(request.getParameters()));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Job parameters could not be serialized", exception);
        }

        return JobBuilder.newJob(RegisteredJob.class)
                .withIdentity(jobKey(id))
                .withDescription(request.getName())
                .usingJobData(data)
                .storeDurably()
                .requestRecovery(true)
                .build();
    }

    private JobDetail buildJob(String id, JobRequest request) {
        JobDataMap data = new JobDataMap();
        data.put("scheduleId", id);
        data.put("name", request.getName());
        data.put("groupName", request.getGroupName());
        data.put("jobType", request.getJobType());
        data.put("handlerType", request.getJobType());
        try {
            data.put("parametersJson", objectMapper.writeValueAsString(request.getParameters()));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Job parameters could not be serialized", exception);
        }
        return JobBuilder.newJob(RegisteredJob.class)
                .withIdentity(jobKey(id))
                .withDescription(request.getName())
                .usingJobData(data)
                .storeDurably()
                .requestRecovery(true)
                .build();
    }

    private Trigger buildTrigger(String id, JobKey jobKey, TriggerRequest request) {
        TriggerBuilder<Trigger> builder = TriggerBuilder.newTrigger()
                .withIdentity(triggerKey(id))
                .forJob(jobKey)
                .withDescription(request.getName());
        builder.usingJobData(buildTriggerData(request));

        if (request.getStartAt() != null) {
            builder.startAt(Date.from(request.getStartAt().toInstant()));
        }

        String timeZoneId = valueOrDefault(request.getTimeZoneId(), "UTC");
        TimeZone timeZone = TimeZone.getTimeZone(ZoneId.of(timeZoneId));
        if (request.getType() == ScheduleType.CRON) {
            org.quartz.CronScheduleBuilder schedule = org.quartz.CronScheduleBuilder
                    .cronSchedule(request.getCronExpression())
                    .inTimeZone(timeZone);
            schedule = applyCronMisfirePolicy(schedule, request.getMisfirePolicy());
            builder.withSchedule(schedule);
        } else {
            SimpleScheduleBuilder schedule;
            if (request.getType() == ScheduleType.ONCE) {
                schedule = SimpleScheduleBuilder.simpleSchedule()
                        .withIntervalInMilliseconds(1)
                        .withRepeatCount(0);
            } else {
                schedule = SimpleScheduleBuilder.simpleSchedule()
                        .withIntervalInMilliseconds(request.getIntervalMillis().longValue());
                if (request.isRepeatForever()) {
                    schedule = schedule.repeatForever();
                } else {
                    schedule = schedule.withRepeatCount(request.getRepeatCount().intValue());
                }
            }
            builder.withSchedule(applySimpleMisfirePolicy(schedule, request.getMisfirePolicy()));
        }

        if (requiresCalendar(request)) {
            builder.modifiedByCalendar(calendarName(id));
        }
        return builder.build();
    }

    private org.quartz.CronScheduleBuilder applyCronMisfirePolicy(
            org.quartz.CronScheduleBuilder schedule, MisfirePolicy policy) {
        if (policy == MisfirePolicy.DO_NOTHING) {
            return schedule.withMisfireHandlingInstructionDoNothing();
        }
        if (policy == MisfirePolicy.IGNORE) {
            return schedule.withMisfireHandlingInstructionIgnoreMisfires();
        }
        return schedule.withMisfireHandlingInstructionFireAndProceed();
    }

    private SimpleScheduleBuilder applySimpleMisfirePolicy(
            SimpleScheduleBuilder schedule, MisfirePolicy policy) {
        if (policy == MisfirePolicy.DO_NOTHING) {
            return schedule.withMisfireHandlingInstructionNextWithExistingCount();
        }
        if (policy == MisfirePolicy.IGNORE) {
            return schedule.withMisfireHandlingInstructionIgnoreMisfires();
        }
        return schedule.withMisfireHandlingInstructionFireNow();
    }

    private JobDataMap buildTriggerData(TriggerRequest request) {
        JobDataMap data = new JobDataMap();
        data.put("type", request.getType().name());
        data.put("cronExpression", valueOrEmpty(request.getCronExpression()));
        data.put("timeZoneId", valueOrDefault(request.getTimeZoneId(), "UTC"));
        data.put("intervalMillis", request.getIntervalMillis() == null
                ? "" : request.getIntervalMillis().toString());
        data.put("repeatCount", request.isRepeatForever()
                ? "-1" : (request.getRepeatCount() == null ? "0" : request.getRepeatCount().toString()));
        data.put("repeatForever", Boolean.toString(request.isRepeatForever()));
        data.put("misfirePolicy", request.getMisfirePolicy().name());
        data.put("startAtEpochMillis", request.getStartAt() == null
                ? "" : Long.toString(request.getStartAt().toInstant().toEpochMilli()));
        data.put("excludeWeekends", Boolean.toString(request.isExcludeWeekends()));
        data.put("excludedDates", joinDates(request.getExcludedDates()));
        return data;
    }

    private TriggerRequest toTriggerRequest(ScheduleRequest request) {
        TriggerRequest triggerRequest = new TriggerRequest();
        triggerRequest.setName(valueOrDefault(request.getTriggerName(), request.getName()));
        triggerRequest.setType(request.getType());
        triggerRequest.setCronExpression(request.getCronExpression());
        triggerRequest.setTimeZoneId(request.getTimeZoneId());
        triggerRequest.setIntervalMillis(request.getIntervalMillis());
        triggerRequest.setRepeatCount(request.getRepeatCount());
        triggerRequest.setRepeatForever(request.isRepeatForever());
        triggerRequest.setStartAt(request.getStartAt());
        triggerRequest.setMisfirePolicy(request.getMisfirePolicy());
        triggerRequest.setExcludeWeekends(request.isExcludeWeekends());
        triggerRequest.setExcludedDates(request.getExcludedDates());
        return triggerRequest;
    }

    private Calendar buildCalendar(TriggerRequest request) {
        TimeZone timeZone = TimeZone.getTimeZone(
                ZoneId.of(valueOrDefault(request.getTimeZoneId(), "UTC")));
        WeeklyCalendar weeklyCalendar = new WeeklyCalendar();
        weeklyCalendar.setTimeZone(timeZone);
        for (int day = 1; day <= 7; day++) {
            weeklyCalendar.setDayExcluded(day, false);
        }
        weeklyCalendar.setDayExcluded(java.util.Calendar.SATURDAY, request.isExcludeWeekends());
        weeklyCalendar.setDayExcluded(java.util.Calendar.SUNDAY, request.isExcludeWeekends());

        HolidayCalendar holidayCalendar = new HolidayCalendar();
        holidayCalendar.setTimeZone(timeZone);
        holidayCalendar.setBaseCalendar(weeklyCalendar);
        for (LocalDate excludedDate : request.getExcludedDates()) {
            holidayCalendar.addExcludedDate(Date.from(
                    excludedDate.atStartOfDay(ZoneId.of(valueOrDefault(request.getTimeZoneId(), "UTC")))
                            .toInstant()));
        }
        return holidayCalendar;
    }

    private boolean requiresCalendar(TriggerRequest request) {
        return request.isExcludeWeekends()
                || (request.getExcludedDates() != null && !request.getExcludedDates().isEmpty());
    }

    private void validateFirstFireTime(Trigger trigger, Calendar calendar) {
        Date firstFireTime = ((OperableTrigger) trigger).computeFirstFireTime(calendar);
        if (firstFireTime == null) {
            throw new IllegalArgumentException(
                    "The schedule and its excluded dates do not allow this trigger to fire");
        }
    }

    private JobDetail requireJob(String id) throws SchedulerException {
        JobDetail job = scheduler.getJobDetail(jobKey(id));
        if (job == null) {
            throw new ScheduleNotFoundException(id);
        }
        return job;
    }

    private Trigger requireTrigger(JobDetail job, String triggerId) throws SchedulerException {
        Trigger trigger = scheduler.getTrigger(triggerKey(triggerId));
        if (trigger == null || isManualExecutionTrigger(trigger)
                || !job.getKey().equals(trigger.getJobKey())) {
            throw new ScheduleNotFoundException(triggerId);
        }
        return trigger;
    }

    private List<? extends Trigger> persistentTriggers(JobKey jobKey) throws SchedulerException {
        List<Trigger> triggers = new ArrayList<Trigger>();
        for (Trigger trigger : scheduler.getTriggersOfJob(jobKey)) {
            if (!isManualExecutionTrigger(trigger)) {
                triggers.add(trigger);
            }
        }
        return triggers;
    }

    private boolean isManualExecutionTrigger(Trigger trigger) {
        return trigger.getJobDataMap().containsKey("requestedExecutionId")
                || trigger.getKey().getName().startsWith("MT_");
    }

    private JobResponse toJobResponse(ScheduleResponse schedule) {
        JobResponse response = new JobResponse();
        response.setId(schedule.getId());
        response.setName(schedule.getName());
        response.setGroupName(schedule.getGroupName());
        response.setJobType(schedule.getJobType());
        response.setParameters(schedule.getParameters());
        response.setState(schedule.getState());
        response.setNextFireTime(schedule.getNextFireTime());
        response.setPreviousFireTime(schedule.getPreviousFireTime());
        response.setLastRunAt(schedule.getLastRunAt());
        response.setLastRunDurationMillis(schedule.getLastRunDurationMillis());
        response.setLastRunStatus(schedule.getLastRunStatus());
        response.setTriggers(schedule.getTriggers());
        return response;
    }

    private ScheduleResponse toResponse(
            JobDetail job, List<? extends Trigger> triggers, Summary latestExecution)
            throws SchedulerException {
        JobDataMap data = job.getJobDataMap();
        ScheduleResponse response = new ScheduleResponse();
        response.setId(data.getString("scheduleId"));
        response.setName(data.getString("name"));
        response.setGroupName(data.getString("groupName"));
        response.setJobType(data.getString("jobType"));
        response.setParameters(parseParameters(data.getString("parametersJson"), response.getId()));
        if (latestExecution != null) {
            response.setLastRunAt(latestExecution.getStartedAt());
            response.setLastRunDurationMillis(latestExecution.getDurationMillis());
            response.setLastRunStatus(latestExecution.getStatus());
        }

        List<TriggerResponse> triggerResponses = new ArrayList<TriggerResponse>(triggers.size());
        for (Trigger trigger : triggers) {
            triggerResponses.add(toTriggerResponse(trigger, data));
        }
        response.setTriggers(triggerResponses);

        if (triggerResponses.isEmpty()) {
            String storedType = emptyToNull(data.getString("type"));
            response.setType(storedType == null ? null : ScheduleType.valueOf(storedType));
            response.setCronExpression(emptyToNull(data.getString("cronExpression")));
            response.setTimeZoneId(emptyToNull(data.getString("timeZoneId")));
            response.setIntervalMillis(parseLong(data.getString("intervalMillis")));
            response.setRepeatCount(parseInteger(data.getString("repeatCount")));
            response.setRepeatForever(Boolean.parseBoolean(data.getString("repeatForever")));
            response.setStartAt(toInstant(parseLong(data.getString("startAtEpochMillis"))));
            String storedPolicy = emptyToNull(data.getString("misfirePolicy"));
            response.setMisfirePolicy(storedPolicy == null ? null : MisfirePolicy.valueOf(storedPolicy));
            response.setExcludeWeekends(Boolean.parseBoolean(data.getString("excludeWeekends")));
            response.setExcludedDates(parseDates(data.getString("excludedDates")));
            response.setState("UNSCHEDULED");
            return response;
        }

        TriggerResponse firstTrigger = triggerResponses.get(0);
        response.setType(firstTrigger.getType());
        response.setCronExpression(firstTrigger.getCronExpression());
        response.setTimeZoneId(firstTrigger.getTimeZoneId());
        response.setIntervalMillis(firstTrigger.getIntervalMillis());
        response.setRepeatCount(firstTrigger.getRepeatCount());
        response.setRepeatForever(firstTrigger.isRepeatForever());
        response.setStartAt(firstTrigger.getStartAt());
        response.setMisfirePolicy(firstTrigger.getMisfirePolicy());
        response.setExcludeWeekends(firstTrigger.isExcludeWeekends());
        response.setExcludedDates(firstTrigger.getExcludedDates());

        boolean hasNormalTrigger = false;
        boolean allPaused = true;
        Instant nextFireTime = null;
        Instant previousFireTime = null;
        for (TriggerResponse trigger : triggerResponses) {
            if ("NORMAL".equals(trigger.getState())) {
                hasNormalTrigger = true;
            }
            if (!"PAUSED".equals(trigger.getState())) {
                allPaused = false;
            }
            if (trigger.getNextFireTime() != null
                    && (nextFireTime == null || trigger.getNextFireTime().isBefore(nextFireTime))) {
                nextFireTime = trigger.getNextFireTime();
            }
            if (trigger.getPreviousFireTime() != null
                    && (previousFireTime == null || trigger.getPreviousFireTime().isAfter(previousFireTime))) {
                previousFireTime = trigger.getPreviousFireTime();
            }
        }
        response.setState(allPaused ? TriggerState.PAUSED.name()
                : hasNormalTrigger ? TriggerState.NORMAL.name() : TriggerState.COMPLETE.name());
        response.setNextFireTime(nextFireTime);
        response.setPreviousFireTime(previousFireTime);
        return response;
    }

    private TriggerResponse toTriggerResponse(Trigger trigger, JobDataMap jobData)
            throws SchedulerException {
        JobDataMap triggerData = trigger.getJobDataMap();
        TriggerResponse response = new TriggerResponse();
        response.setId(trigger.getKey().getName());
        response.setName(valueOrDefault(trigger.getDescription(), trigger.getKey().getName()));
        response.setType(ScheduleType.valueOf(dataValue(triggerData, jobData, "type")));
        response.setCronExpression(emptyToNull(dataValue(triggerData, jobData, "cronExpression")));
        response.setTimeZoneId(dataValue(triggerData, jobData, "timeZoneId"));
        response.setIntervalMillis(parseLong(dataValue(triggerData, jobData, "intervalMillis")));
        response.setRepeatCount(parseInteger(dataValue(triggerData, jobData, "repeatCount")));
        response.setRepeatForever(Boolean.parseBoolean(dataValue(triggerData, jobData, "repeatForever")));
        response.setStartAt(toInstant(parseLong(dataValue(triggerData, jobData, "startAtEpochMillis"))));
        response.setMisfirePolicy(MisfirePolicy.valueOf(dataValue(triggerData, jobData, "misfirePolicy")));
        response.setExcludeWeekends(Boolean.parseBoolean(dataValue(triggerData, jobData, "excludeWeekends")));
        response.setExcludedDates(parseDates(dataValue(triggerData, jobData, "excludedDates")));
        response.setState(scheduler.getTriggerState(trigger.getKey()).name());
        response.setNextFireTime(toInstant(trigger.getNextFireTime()));
        response.setPreviousFireTime(toInstant(trigger.getPreviousFireTime()));
        return response;
    }

    private String dataValue(JobDataMap triggerData, JobDataMap jobData, String key) {
        String value = triggerData.getString(key);
        return value == null ? jobData.getString(key) : value;
    }

    private String joinDates(List<LocalDate> dates) {
        if (dates == null || dates.isEmpty()) {
            return "";
        }
        StringBuilder value = new StringBuilder();
        for (LocalDate date : dates) {
            if (value.length() > 0) {
                value.append(',');
            }
            value.append(date.toString());
        }
        return value.toString();
    }

    private List<LocalDate> parseDates(String dates) {
        if (dates == null || dates.isEmpty()) {
            return Collections.emptyList();
        }
        List<LocalDate> parsedDates = new ArrayList<LocalDate>();
        for (String date : dates.split(",")) {
            parsedDates.add(LocalDate.parse(date));
        }
        return parsedDates;
    }

    private Map<String, Object> parseParameters(String parametersJson, String scheduleId) {
        if (parametersJson == null || parametersJson.isEmpty()) {
            return new HashMap<String, Object>();
        }
        try {
            return objectMapper.readValue(parametersJson, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored parameters are invalid for schedule " + scheduleId, exception);
        }
    }

    private Long parseLong(String value) {
        return value == null || value.isEmpty() ? null : Long.valueOf(value);
    }

    private Integer parseInteger(String value) {
        return value == null || value.isEmpty() ? null : Integer.valueOf(value);
    }

    private Instant toInstant(Long epochMillis) {
        return epochMillis == null ? null : Instant.ofEpochMilli(epochMillis.longValue());
    }

    private Instant toInstant(Date date) {
        return date == null ? null : date.toInstant();
    }

    private String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private String valueOrEmpty(String value) {
        return value == null ? "" : value;
    }

    private String valueOrDefault(String value, String defaultValue) {
        return value == null || value.trim().isEmpty() ? defaultValue : value;
    }

    private JobKey jobKey(String id) {
        return new JobKey(id, JOB_GROUP);
    }

    private TriggerKey triggerKey(String id) {
        return new TriggerKey(id, TRIGGER_GROUP);
    }

    private String calendarName(String id) {
        return "calendar-" + id;
    }
}
