package com.corescheduler.api;

import com.corescheduler.domain.MisfirePolicy;
import com.corescheduler.domain.ScheduleType;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class TriggerResponse {

    private String id;
    private String name;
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
    private String state;
    private Instant nextFireTime;
    private Instant previousFireTime;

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
}
