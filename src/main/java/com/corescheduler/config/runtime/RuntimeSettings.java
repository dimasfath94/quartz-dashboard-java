package com.corescheduler.config.runtime;

public class RuntimeSettings {

    private final boolean loginRequired;
    private final String loginApiUrl;
    private final String uiTitle;
    private final String defaultTimeZone;
    private final String defaultMisfirePolicy;
    private final int quartzThreadCount;
    private final int quartzThreadPriority;
    private final boolean quartzClustered;
    private final long quartzClusterCheckinInterval;
    private final long quartzMisfireThreshold;

    public RuntimeSettings(
            boolean loginRequired,
            String loginApiUrl,
            String uiTitle,
            String defaultTimeZone,
            String defaultMisfirePolicy,
            int quartzThreadCount,
            int quartzThreadPriority,
            boolean quartzClustered,
            long quartzClusterCheckinInterval,
            long quartzMisfireThreshold) {
        this.loginRequired = loginRequired;
        this.loginApiUrl = loginApiUrl;
        this.uiTitle = uiTitle;
        this.defaultTimeZone = defaultTimeZone;
        this.defaultMisfirePolicy = defaultMisfirePolicy;
        this.quartzThreadCount = quartzThreadCount;
        this.quartzThreadPriority = quartzThreadPriority;
        this.quartzClustered = quartzClustered;
        this.quartzClusterCheckinInterval = quartzClusterCheckinInterval;
        this.quartzMisfireThreshold = quartzMisfireThreshold;
    }

    public boolean isLoginRequired() {
        return loginRequired;
    }

    public String getLoginApiUrl() {
        return loginApiUrl;
    }

    public String getUiTitle() {
        return uiTitle;
    }

    public String getDefaultTimeZone() {
        return defaultTimeZone;
    }

    public String getDefaultMisfirePolicy() {
        return defaultMisfirePolicy;
    }

    public int getQuartzThreadCount() {
        return quartzThreadCount;
    }

    public int getQuartzThreadPriority() {
        return quartzThreadPriority;
    }

    public boolean isQuartzClustered() {
        return quartzClustered;
    }

    public long getQuartzClusterCheckinInterval() {
        return quartzClusterCheckinInterval;
    }

    public long getQuartzMisfireThreshold() {
        return quartzMisfireThreshold;
    }
}
