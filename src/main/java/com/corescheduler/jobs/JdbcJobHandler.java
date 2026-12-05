package com.corescheduler.jobs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

@Component
public class JdbcJobHandler implements JobHandler {

    private static final int MAX_SQL_LENGTH = 32768;
    private static final int MAX_PARAMETERS = 1000;

    private final String allowedUrlPrefixes;
    private final int defaultTimeoutSeconds;
    private final JobCredentialService credentialService;

    public JdbcJobHandler(
            @Value("${core-scheduler.executors.jdbc.allowed-url-prefixes:}") String allowedUrlPrefixes,
            @Value("${core-scheduler.executors.jdbc.query-timeout-seconds:60}") int defaultTimeoutSeconds,
            JobCredentialService credentialService) {
        if (defaultTimeoutSeconds < 1 || defaultTimeoutSeconds > 86400) {
            throw new IllegalArgumentException("Default JDBC timeout must be between 1 and 86400 seconds");
        }
        this.allowedUrlPrefixes = allowedUrlPrefixes;
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
        this.credentialService = credentialService;
    }

    @Override
    public String getType() {
        return "jdbc";
    }

    @Override
    public void validate(Map<String, Object> parameters) {
        String jdbcUrl = requiredString(parameters.get("jdbcUrl"), "jdbcUrl");
        if (jdbcUrl.length() > 4096) {
            throw new IllegalArgumentException("JDBC URL must not exceed 4096 characters");
        }
        if (!isAllowedUrl(jdbcUrl)) {
            throw new IllegalArgumentException(
                    "JDBC URL prefix must be configured in SCHEDULER_JDBC_ALLOWED_URL_PREFIXES");
        }
        if (java.util.regex.Pattern.compile("(?i)[?;&](user(name)?|password|pwd)=")
                .matcher(jdbcUrl).find()) {
            throw new IllegalArgumentException(
                    "JDBC URLs must not contain credentials; use the credentials object");
        }
        String mode = requiredString(parameters.get("mode"), "mode").toLowerCase(Locale.ROOT);
        if (!"query".equals(mode) && !"update".equals(mode) && !"procedure".equals(mode)) {
            throw new IllegalArgumentException("JDBC mode must be query, update, or procedure");
        }
        String sql = requiredString(parameters.get("sql"), "sql");
        if (sql.length() > MAX_SQL_LENGTH) {
            throw new IllegalArgumentException("JDBC SQL must not exceed " + MAX_SQL_LENGTH + " characters");
        }
        parameters(parameters.get("sqlParameters"));
        long timeout = number(parameters.get("timeoutSeconds"), defaultTimeoutSeconds, "timeoutSeconds");
        if (timeout < 1 || timeout > 86400) {
            throw new IllegalArgumentException("JDBC timeoutSeconds must be between 1 and 86400");
        }
    }

    @Override
    public void execute(Map<String, Object> parameters, String scheduleId) throws Exception {
        validate(parameters);
        String mode = requiredString(parameters.get("mode"), "mode").toLowerCase(Locale.ROOT);
        String jdbcUrl = requiredString(parameters.get("jdbcUrl"), "jdbcUrl");
        String sql = requiredString(parameters.get("sql"), "sql");
        int timeout = (int) number(parameters.get("timeoutSeconds"), defaultTimeoutSeconds, "timeoutSeconds");
        Map<String, String> credentials = credentialService.load(scheduleId);
        Properties connectionProperties = new Properties();
        String username = credentials.get("username");
        String password = credentials.get("password");
        if (username != null || password != null) {
            if (username == null) {
                throw new IllegalStateException("JDBC authentication requires a username");
            }
            connectionProperties.setProperty("user", username);
            connectionProperties.setProperty("password", password == null ? "" : password);
        }

        try (Connection connection = DriverManager.getConnection(jdbcUrl, connectionProperties)) {
            if ("procedure".equals(mode)) {
                executeProcedure(connection, sql, parameters(parameters.get("sqlParameters")), timeout);
            } else {
                executeStatement(connection, mode, sql, parameters(parameters.get("sqlParameters")), timeout);
            }
        }
    }

    private void executeStatement(
            Connection connection,
            String mode,
            String sql,
            List<?> values,
            int timeout) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(timeout);
            bind(statement, values);
            if ("query".equals(mode)) {
                statement.setMaxRows(1000);
                try (ResultSet resultSet = statement.executeQuery()) {
                    int rows = 0;
                    while (resultSet.next()) {
                        rows++;
                    }
                    org.slf4j.LoggerFactory.getLogger(JdbcJobHandler.class)
                            .info("JDBC query completed: rows={}, columns={}", rows,
                                    resultSet.getMetaData().getColumnCount());
                }
            } else {
                int affected = statement.executeUpdate();
                org.slf4j.LoggerFactory.getLogger(JdbcJobHandler.class)
                        .info("JDBC update completed: affectedRows={}", affected);
            }
        }
    }

    private void executeProcedure(Connection connection, String sql, List<?> values, int timeout)
            throws Exception {
        try (CallableStatement statement = connection.prepareCall(sql)) {
            statement.setQueryTimeout(timeout);
            bind(statement, values);
            boolean hasResult = statement.execute();
            if (hasResult) {
                try (ResultSet resultSet = statement.getResultSet()) {
                    int rows = 0;
                    while (rows < 1000 && resultSet.next()) {
                        rows++;
                    }
                    org.slf4j.LoggerFactory.getLogger(JdbcJobHandler.class)
                            .info("JDBC procedure completed: rows={}, columns={}", rows,
                                    resultSet.getMetaData().getColumnCount());
                }
            } else {
                org.slf4j.LoggerFactory.getLogger(JdbcJobHandler.class)
                        .info("JDBC procedure completed: updateCount={}", statement.getUpdateCount());
            }
        }
    }

    private void bind(PreparedStatement statement, List<?> values) throws Exception {
        for (int index = 0; index < values.size(); index++) {
            Object value = values.get(index);
            if (value instanceof Map || value instanceof List) {
                throw new IllegalArgumentException("SQL parameter values must be scalar JSON values");
            }
            statement.setObject(index + 1, value);
        }
    }

    private List<?> parameters(Object value) {
        if (value == null) {
            return Collections.emptyList();
        }
        if (!(value instanceof List)) {
            throw new IllegalArgumentException("sqlParameters must be an array");
        }
        List<?> values = (List<?>) value;
        if (values.size() > MAX_PARAMETERS) {
            throw new IllegalArgumentException("At most " + MAX_PARAMETERS + " SQL parameters are allowed");
        }
        return new ArrayList<Object>(values);
    }

    private boolean isAllowedUrl(String jdbcUrl) {
        if (allowedUrlPrefixes == null || allowedUrlPrefixes.trim().isEmpty()) {
            return false;
        }
        String candidate = jdbcUrl.toLowerCase(Locale.ROOT);
        for (String prefix : allowedUrlPrefixes.split(",")) {
            String allowed = prefix.trim().toLowerCase(Locale.ROOT);
            if (!allowed.isEmpty() && candidate.startsWith(allowed)) {
                return true;
            }
        }
        return false;
    }

    private String requiredString(Object value, String name) {
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return ((String) value).trim();
    }

    private long number(Object value, long defaultValue, String name) {
        if (value == null) {
            return defaultValue;
        }
        if (!(value instanceof Number)) {
            throw new IllegalArgumentException(name + " must be a number");
        }
        return ((Number) value).longValue();
    }
}
