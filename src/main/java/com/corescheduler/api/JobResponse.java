package com.corescheduler.api;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class JobResponse {

    private String id;
    private String name;
    private String groupName;
    private String jobType;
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
