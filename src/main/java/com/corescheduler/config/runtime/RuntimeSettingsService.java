package com.corescheduler.config.runtime;

import com.corescheduler.domain.MisfirePolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.ZoneId;
import java.util.Locale;

@Service
public class RuntimeSettingsService {

    private static final String SELECT_SETTING =
            "SELECT CONFIG_VALUE FROM CORE_SCHEDULER_CONFIG WHERE CONFIG_KEY = ?";
    private static final String UPDATE_SETTING =
            "UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ?, UPDATED_AT = CURRENT_TIMESTAMP "
                    + "WHERE CONFIG_KEY = ?";

    private final JdbcTemplate jdbcTemplate;

    public RuntimeSettingsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public RuntimeSettings getSettings() {
        return new RuntimeSettings(
                Boolean.parseBoolean(getRequired("isLogin")),
                getRequired("loginApiUrl"),
                getRequired("uiTitle"),
                getRequired("defaultTimeZone"),
                getRequired("defaultMisfirePolicy"),
                getRequiredInt("quartzThreadCount"),
                getRequiredInt("quartzThreadPriority"),
                Boolean.parseBoolean(getRequired("quartzClustered")),
                getRequiredLong("quartzClusterCheckinInterval"),
                getRequiredLong("quartzMisfireThreshold"));
    }

    public boolean isLoginRequired() {
        return Boolean.parseBoolean(getRequired("isLogin"));
    }

    public String getLoginApiUrl() {
        return getRequired("loginApiUrl");
    }

    @Transactional
    public RuntimeSettings update(RuntimeSettingsUpdateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Settings are required");
        }
        String loginApiUrl = request.getLoginApiUrl() == null ? "" : request.getLoginApiUrl().trim();
        validateLoginUrl(loginApiUrl);
        if (request.isLoginRequired() && loginApiUrl.isEmpty()) {
            throw new IllegalArgumentException(
                    "Configure the LDAP login API URL before requiring login");
        }
        if (request.getDefaultMisfirePolicy() == null) {
            throw new IllegalArgumentException("A default misfire policy is required");
        }
        if (request.getQuartzThreadCount() == null
                || request.getQuartzThreadPriority() == null
                || request.getQuartzClustered() == null
                || request.getQuartzClusterCheckinInterval() == null
                || request.getQuartzMisfireThreshold() == null) {
            throw new IllegalArgumentException("Quartz bootstrap settings are required");
        }
        try {
            ZoneId.of(request.getDefaultTimeZone());
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(
                    "Invalid default time zone: " + request.getDefaultTimeZone(), exception);
        }

        updateSetting("isLogin", Boolean.toString(request.isLoginRequired()));
        updateSetting("loginApiUrl", loginApiUrl);
        updateSetting("uiTitle", request.getUiTitle().trim());
        updateSetting("defaultTimeZone", request.getDefaultTimeZone().trim());
        updateSetting("defaultMisfirePolicy", request.getDefaultMisfirePolicy().name());
        updateSetting("quartzThreadCount", request.getQuartzThreadCount().toString());
        updateSetting("quartzThreadPriority", request.getQuartzThreadPriority().toString());
        updateSetting("quartzClustered", request.getQuartzClustered().toString());
        updateSetting("quartzClusterCheckinInterval",
                request.getQuartzClusterCheckinInterval().toString());
        updateSetting("quartzMisfireThreshold", request.getQuartzMisfireThreshold().toString());
        return getSettings();
    }

    private void validateLoginUrl(String value) {
        if (value.isEmpty()) {
            return;
        }
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Login API URL must be a valid absolute URL", exception);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        boolean localHttp = "http".equals(scheme)
                && ("localhost".equalsIgnoreCase(uri.getHost())
                || "127.0.0.1".equals(uri.getHost())
                || "::1".equals(uri.getHost()));
        if ((!"https".equals(scheme) && !localHttp)
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getFragment() != null) {
            throw new IllegalArgumentException(
                    "Login API URL must use HTTPS; HTTP is allowed only for localhost");
        }
    }

    private String getRequired(String key) {
        String value = jdbcTemplate.queryForObject(SELECT_SETTING, String.class, key);
        if (value == null) {
            throw new IllegalStateException("Runtime setting is missing: " + key);
        }
        return value;
    }

    private int getRequiredInt(String key) {
        return Integer.parseInt(getRequired(key));
    }

    private long getRequiredLong(String key) {
        return Long.parseLong(getRequired(key));
    }

    private void updateSetting(String key, String value) {
        if (jdbcTemplate.update(UPDATE_SETTING, value, key) != 1) {
            throw new IllegalStateException("Runtime setting could not be updated: " + key);
        }
    }
}
