package com.corescheduler.api;

import com.corescheduler.domain.MisfirePolicy;
import com.corescheduler.domain.ScheduleType;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ScheduleResponse {

    private String id;
    private String name;
    private String groupName;
    private String jobType;
    private ScheduleType type;
    private String cronExpression;
    private String timeZoneId;
    private Long intervalMillis;
    private Integer repeatCount;
    private boolean repeatForever;
    private Instant startAt;
    private MisfirePolicy misfirePolicy;
    private boolean excludeWeekends;
    private List<LocalDate> excludedDates = new ArrayList<LocalDate>();
    private Map<String, Object> parameters;
    private String state;
    private Instant nextFireTime;
    private Instant previousFireTime;
    private Instant lastRunAt;
    private Long lastRunDurationMillis;
    private String lastRunStatus;
    private List<TriggerResponse> triggers = new ArrayList<TriggerResponse>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public String getJobType() {
        return jobType;
    }

    public void setJobType(String jobType) {
        this.jobType = jobType;
    }

    public ScheduleType getType() {
        return type;
    }

    public void setType(ScheduleType type) {
        this.type = type;
    }

    public String getCronExpression() {
        return cronExpression;
    }

    public void setCronExpression(String cronExpression) {
        this.cronExpression = cronExpression;
    }

    public String getTimeZoneId() {
        return timeZoneId;
    }

    public void setTimeZoneId(String timeZoneId) {
        this.timeZoneId = timeZoneId;
    }

    public Long getIntervalMillis() {
        return intervalMillis;
    }

    public void setIntervalMillis(Long intervalMillis) {
        this.intervalMillis = intervalMillis;
    }

    public Integer getRepeatCount() {
        return repeatCount;
    }

    public void setRepeatCount(Integer repeatCount) {
        this.repeatCount = repeatCount;
    }

    public boolean isRepeatForever() {
        return repeatForever;
    }

    public void setRepeatForever(boolean repeatForever) {
        this.repeatForever = repeatForever;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public void setStartAt(Instant startAt) {
        this.startAt = startAt;
    }

    public MisfirePolicy getMisfirePolicy() {
        return misfirePolicy;
    }

    public void setMisfirePolicy(MisfirePolicy misfirePolicy) {
        this.misfirePolicy = misfirePolicy;
    }

    public boolean isExcludeWeekends() {
        return excludeWeekends;
    }

    public void setExcludeWeekends(boolean excludeWeekends) {
        this.excludeWeekends = excludeWeekends;
    }

    public List<LocalDate> getExcludedDates() {
        return excludedDates;
    }

    public void setExcludedDates(List<LocalDate> excludedDates) {
        this.excludedDates = excludedDates;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public Instant getNextFireTime() {
        return nextFireTime;
    }

    public void setNextFireTime(Instant nextFireTime) {
        this.nextFireTime = nextFireTime;
    }

    public Instant getPreviousFireTime() {
        return previousFireTime;
    }

    public void setPreviousFireTime(Instant previousFireTime) {
        this.previousFireTime = previousFireTime;
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public void setLastRunAt(Instant lastRunAt) {
        this.lastRunAt = lastRunAt;
    }

    public Long getLastRunDurationMillis() {
        return lastRunDurationMillis;
    }

    public void setLastRunDurationMillis(Long lastRunDurationMillis) {
        this.lastRunDurationMillis = lastRunDurationMillis;
    }

    public String getLastRunStatus() {
        return lastRunStatus;
    }

    public void setLastRunStatus(String lastRunStatus) {
        this.lastRunStatus = lastRunStatus;
    }

    public List<TriggerResponse> getTriggers() {
        return Collections.unmodifiableList(triggers);
    }

    public void setTriggers(List<TriggerResponse> triggers) {
        this.triggers = new ArrayList<TriggerResponse>(triggers);
    }
}
