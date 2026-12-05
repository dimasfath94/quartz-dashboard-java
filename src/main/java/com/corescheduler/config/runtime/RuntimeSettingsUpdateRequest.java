package com.corescheduler.config.runtime;

import com.corescheduler.domain.MisfirePolicy;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

public class RuntimeSettingsUpdateRequest {

    private boolean loginRequired;

    @Size(max = 1000)
    private String loginApiUrl = "";

    @NotBlank
    @Size(max = 80)
    private String uiTitle;

    @NotBlank
    @Size(max = 64)
    private String defaultTimeZone;

    private MisfirePolicy defaultMisfirePolicy;

    @Min(1)
    @Max(100)
    private Integer quartzThreadCount;

    @Min(1)
    @Max(10)
    private Integer quartzThreadPriority;

    @NotNull
    private Boolean quartzClustered;

    @Min(5000L)
    @Max(3600000L)
    private Long quartzClusterCheckinInterval;

    @Min(1000L)
    @Max(86400000L)
    private Long quartzMisfireThreshold;

    public boolean isLoginRequired() {
        return loginRequired;
    }

    public void setLoginRequired(boolean loginRequired) {
        this.loginRequired = loginRequired;
    }

    public String getLoginApiUrl() {
        return loginApiUrl;
    }

    public void setLoginApiUrl(String loginApiUrl) {
        this.loginApiUrl = loginApiUrl;
    }

    public String getUiTitle() {
        return uiTitle;
    }

    public void setUiTitle(String uiTitle) {
        this.uiTitle = uiTitle;
    }

    public String getDefaultTimeZone() {
        return defaultTimeZone;
    }

    public void setDefaultTimeZone(String defaultTimeZone) {
        this.defaultTimeZone = defaultTimeZone;
    }

    public MisfirePolicy getDefaultMisfirePolicy() {
        return defaultMisfirePolicy;
    }

    public void setDefaultMisfirePolicy(MisfirePolicy defaultMisfirePolicy) {
        this.defaultMisfirePolicy = defaultMisfirePolicy;
    }

    public Integer getQuartzThreadCount() {
        return quartzThreadCount;
    }

    public void setQuartzThreadCount(Integer quartzThreadCount) {
        this.quartzThreadCount = quartzThreadCount;
    }

    public Integer getQuartzThreadPriority() {
        return quartzThreadPriority;
    }

    public void setQuartzThreadPriority(Integer quartzThreadPriority) {
        this.quartzThreadPriority = quartzThreadPriority;
    }

    public Boolean getQuartzClustered() {
        return quartzClustered;
    }

    public void setQuartzClustered(Boolean quartzClustered) {
        this.quartzClustered = quartzClustered;
    }

    public Long getQuartzClusterCheckinInterval() {
        return quartzClusterCheckinInterval;
    }

    public void setQuartzClusterCheckinInterval(Long quartzClusterCheckinInterval) {
        this.quartzClusterCheckinInterval = quartzClusterCheckinInterval;
    }

    public Long getQuartzMisfireThreshold() {
        return quartzMisfireThreshold;
    }

    public void setQuartzMisfireThreshold(Long quartzMisfireThreshold) {
        this.quartzMisfireThreshold = quartzMisfireThreshold;
    }
}
