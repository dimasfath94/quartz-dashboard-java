package com.corescheduler.jobs;

import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpEntityEnclosingRequestBase;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpHead;
import org.apache.http.client.methods.HttpOptions;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.client.utils.URIBuilder;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class HttpJobHandler implements JobHandler {

    private static final int MAX_RESPONSE_BYTES = 65536;
    private static final int MAX_REQUEST_BODY_BYTES = 1048576;
    private static final Set<String> ALLOWED_METHODS;

    static {
        Set<String> methods = new HashSet<String>();
        methods.add("GET");
        methods.add("POST");
        methods.add("PUT");
        methods.add("PATCH");
        methods.add("DELETE");
        methods.add("HEAD");
        methods.add("OPTIONS");
        ALLOWED_METHODS = Collections.unmodifiableSet(methods);
    }

    private final String allowedHosts;
    private final int connectTimeoutMillis;
    private final int readTimeoutMillis;
    private final JobCredentialService credentialService;

    public HttpJobHandler(
            @Value("${core-scheduler.executors.http.allowed-hosts:}") String allowedHosts,
            @Value("${core-scheduler.executors.http.connect-timeout-millis:10000}") int connectTimeoutMillis,
            @Value("${core-scheduler.executors.http.read-timeout-millis:30000}") int readTimeoutMillis,
            JobCredentialService credentialService) {
        if (connectTimeoutMillis < 1 || readTimeoutMillis < 1) {
            throw new IllegalArgumentException("HTTP timeouts must be positive");
        }
        this.allowedHosts = allowedHosts;
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.readTimeoutMillis = readTimeoutMillis;
        this.credentialService = credentialService;
    }

    @Override
    public String getType() {
        return "http";
    }

    @Override
    public void validate(Map<String, Object> parameters) {
        URI uri = requestUri(parameters);
        String scheme = uri.getScheme();
        if (scheme == null) {
            throw new IllegalArgumentException("HTTP job URL must include a scheme");
        }
        scheme = scheme.toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new IllegalArgumentException("HTTP job URL must use HTTP or HTTPS");
        }
        if (!containsHost(uri.getHost())) {
            throw new IllegalArgumentException(
                    "HTTP job host must be listed in SCHEDULER_HTTP_ALLOWED_HOSTS");
        }
        String method = requiredString(parameters.get("method"), "method").toUpperCase(Locale.ROOT);
        if (!ALLOWED_METHODS.contains(method)) {
            throw new IllegalArgumentException(
                    "HTTP method must be GET, POST, PUT, PATCH, DELETE, HEAD, or OPTIONS");
        }
        Object body = parameters.get("body");
        if (body != null && !(body instanceof String)) {
            throw new IllegalArgumentException("HTTP body must be a string");
        }
        if (body instanceof String
                && ((String) body).getBytes(StandardCharsets.UTF_8).length > MAX_REQUEST_BODY_BYTES) {
            throw new IllegalArgumentException("HTTP body must not exceed 1 MiB");
        }
        if (isBodylessMethod(method) && body != null) {
            throw new IllegalArgumentException(
                    "HTTP " + method + " jobs must not include a request body");
        }
        validateHeaders(parameters.get("headers"));
        validateApiKeyHeader(parameters.get("apiKeyHeader"));
    }

    @Override
    public void execute(Map<String, Object> parameters, String scheduleId) throws Exception {
        validate(parameters);
        URI uri = requestUri(parameters);
        String method = requiredString(parameters.get("method"), "method").toUpperCase(Locale.ROOT);
        HttpRequestBase request = createRequest(method, uri);
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectTimeout(connectTimeoutMillis)
                .setConnectionRequestTimeout(connectTimeoutMillis)
                .setSocketTimeout(readTimeoutMillis)
                .build();
        request.setConfig(requestConfig);
        request.setHeader("Accept", "application/json, text/plain, */*");

        Object headerValue = parameters.get("headers");
        if (headerValue instanceof Map) {
            for (Map.Entry<?, ?> header : ((Map<?, ?>) headerValue).entrySet()) {
                request.setHeader((String) header.getKey(), (String) header.getValue());
            }
        }

        Map<String, String> credentials = credentialService.load(scheduleId);
        applyAuthorization(request, credentials, parameters);
        Object bodyValue = parameters.get("body");
        if (bodyValue instanceof String) {
            if (!(request instanceof HttpEntityEnclosingRequestBase)) {
                throw new IllegalArgumentException("HTTP " + method + " jobs cannot include a request body");
            }
            byte[] body = ((String) bodyValue).getBytes(StandardCharsets.UTF_8);
            if (request.getFirstHeader("Content-Type") == null) {
                request.setHeader("Content-Type", "application/json; charset=utf-8");
            }
            ((HttpEntityEnclosingRequestBase) request).setEntity(new ByteArrayEntity(body));
        }

        try (CloseableHttpClient client = HttpClients.custom()
                .disableRedirectHandling()
                .disableCookieManagement()
                .setDefaultRequestConfig(requestConfig)
                .build();
             CloseableHttpResponse response = client.execute(request)) {
            HttpEntity entity = response.getEntity();
            if (entity != null) {
                drainBounded(entity.getContent());
            }
            int status = response.getStatusLine().getStatusCode();
            if (status < 200 || status >= 300) {
                throw new IllegalStateException("HTTP job returned status " + status);
            }
        }
    }

    private HttpRequestBase createRequest(String method, URI uri) {
        if ("GET".equals(method)) {
            return new HttpGet(uri);
        }
        if ("HEAD".equals(method)) {
            return new HttpHead(uri);
        }
        if ("OPTIONS".equals(method)) {
            return new HttpOptions(uri);
        }
        return new EntityRequest(method, uri);
    }

    private void applyAuthorization(
            HttpRequestBase request, Map<String, String> credentials, Map<String, Object> parameters) {
        String token = credentials.get("token");
        String username = credentials.get("username");
        String password = credentials.get("password");
        String apiKey = credentials.get("apiKey");
        int authenticationMethods = (token == null ? 0 : 1)
                + (username == null && password == null ? 0 : 1)
                + (apiKey == null ? 0 : 1);
        if (authenticationMethods > 1) {
            throw new IllegalStateException(
                    "Specify only one HTTP authentication method: Bearer, Basic, or API key");
        }
        if (token != null) {
            request.setHeader("Authorization", "Bearer " + token);
        } else if (username != null || password != null) {
            if (username == null) {
                throw new IllegalStateException("HTTP basic authentication requires a username");
            }
            String pair = username + ":" + (password == null ? "" : password);
            request.setHeader("Authorization", "Basic "
                    + Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8)));
        } else if (apiKey != null) {
            if (apiKey.indexOf('\r') >= 0 || apiKey.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("API key must not contain line breaks");
            }
            request.setHeader(apiKeyHeader(parameters), apiKey);
        }
    }

    private URI requestUri(Map<String, Object> parameters) {
        String value = requiredString(parameters.get("url"), "url");
        if (value.length() > 4096) {
            throw new IllegalArgumentException("HTTP job URL must not exceed 4096 characters");
        }
        try {
            URI uri = new URI(value);
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                    || uri.getPort() == 0 || uri.getPort() > 65535) {
                throw new IllegalArgumentException(
                        "HTTP job URL must include a valid host and must not include credentials or a fragment");
            }
            validateQueryParameters(parameters.get("queryParams"));
            if (hasSensitiveQuery(uri.getRawQuery())) {
                throw new IllegalArgumentException(
                        "HTTP URL must not contain credentials in its query string; use the credentials object");
            }

            URIBuilder uriBuilder = new URIBuilder(uri);
            addQueryParameters(uriBuilder, parameters.get("queryParams"));
            URI requestUri = uriBuilder.build();
            if (requestUri.toASCIIString().length() > 8192) {
                throw new IllegalArgumentException("HTTP request URL must not exceed 8192 characters");
            }
            if (hasSensitiveQuery(requestUri.getRawQuery())) {
                throw new IllegalArgumentException(
                        "Sensitive query parameters must use the encrypted credentials object");
            }
            return requestUri;
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("HTTP job URL is invalid", exception);
        }
    }

    private void validateQueryParameters(Object value) {
        if (value == null) {
            return;
        }
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("HTTP queryParams must be a JSON object");
        }
        Map<?, ?> queryParameters = (Map<?, ?>) value;
        if (queryParameters.size() > 100) {
            throw new IllegalArgumentException("At most 100 HTTP query parameters are allowed");
        }
        for (Map.Entry<?, ?> parameter : queryParameters.entrySet()) {
            if (!(parameter.getKey() instanceof String)) {
                throw new IllegalArgumentException("HTTP query parameter names must be strings");
            }
            String name = (String) parameter.getKey();
            if (name.trim().isEmpty() || name.length() > 256 || isSensitiveQueryName(name)) {
                throw new IllegalArgumentException(
                        "Sensitive or invalid query parameter names are not allowed");
            }
            Object parameterValue = parameter.getValue();
            if (parameterValue instanceof Collection) {
                for (Object item : (Collection<?>) parameterValue) {
                    validateQueryValue(item);
                }
            } else {
                validateQueryValue(parameterValue);
            }
        }
    }

    private void validateQueryValue(Object value) {
        if (!(value instanceof String) && !(value instanceof Number) && !(value instanceof Boolean)) {
            throw new IllegalArgumentException(
                    "HTTP query parameter values must be strings, numbers, booleans, or arrays of these values");
        }
        if (value.toString().length() > 4096) {
            throw new IllegalArgumentException("HTTP query parameter values must not exceed 4096 characters");
        }
    }

    private void addQueryParameters(URIBuilder uriBuilder, Object value) {
        if (!(value instanceof Map)) {
            return;
        }
        for (Map.Entry<?, ?> parameter : ((Map<?, ?>) value).entrySet()) {
            String name = (String) parameter.getKey();
            Object parameterValue = parameter.getValue();
            if (parameterValue instanceof Collection) {
                for (Object item : (Collection<?>) parameterValue) {
                    uriBuilder.addParameter(name, item.toString());
                }
            } else {
                uriBuilder.addParameter(name, parameterValue.toString());
            }
        }
    }

    private boolean isBodylessMethod(String method) {
        return "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method);
    }

    private String apiKeyHeader(Map<String, Object> parameters) {
        Object value = parameters.get("apiKeyHeader");
        return value == null ? "X-API-Key" : (String) value;
    }

    private void validateApiKeyHeader(Object value) {
        if (value == null) {
            return;
        }
        if (!(value instanceof String)) {
            throw new IllegalArgumentException("apiKeyHeader must be a string");
        }
        String name = ((String) value).trim();
        String lowerName = name.toLowerCase(Locale.ROOT);
        if (!name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,200}")
                || "authorization".equals(lowerName)
                || "host".equals(lowerName)
                || "content-length".equals(lowerName)
                || "connection".equals(lowerName)
                || "transfer-encoding".equals(lowerName)
                || "cookie".equals(lowerName)
                || "set-cookie".equals(lowerName)) {
            throw new IllegalArgumentException("apiKeyHeader is invalid or reserved");
        }
    }

    private boolean containsHost(String host) {
        if (allowedHosts == null || allowedHosts.trim().isEmpty()) {
            return false;
        }
        for (String allowedHost : allowedHosts.split(",")) {
            if (host.equalsIgnoreCase(allowedHost.trim())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSensitiveQuery(String query) {
        return query != null
                && java.util.regex.Pattern.compile(
                        "(?i)(^|&)([^=]*(password|passwd|token|secret|api[_-]?key)[^=]*)=")
                .matcher(query)
                .find();
    }

    private boolean isSensitiveQueryName(String name) {
        return java.util.regex.Pattern.compile(
                "(?i).*(password|passwd|token|secret|api[_-]?key).*")
                .matcher(name)
                .matches();
    }

    private void validateHeaders(Object value) {
        if (value == null) {
            return;
        }
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("HTTP headers must be a JSON object");
        }
        if (((Map<?, ?>) value).size() > 50) {
            throw new IllegalArgumentException("At most 50 HTTP headers are allowed");
        }
        for (Map.Entry<?, ?> header : ((Map<?, ?>) value).entrySet()) {
            if (!(header.getKey() instanceof String) || !(header.getValue() instanceof String)) {
                throw new IllegalArgumentException("HTTP header names and values must be strings");
            }
            String name = (String) header.getKey();
            String lowerName = name.toLowerCase(Locale.ROOT);
            String content = (String) header.getValue();
            if (!name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
                    || "authorization".equals(lowerName)
                    || "host".equals(lowerName)
                    || "content-length".equals(lowerName)
                    || "connection".equals(lowerName)
                    || "transfer-encoding".equals(lowerName)
                    || "cookie".equals(lowerName)
                    || "set-cookie".equals(lowerName)
                    || lowerName.matches(".*(token|secret|password|api[-_]?key).*")
                    || content.indexOf('\r') >= 0
                    || content.indexOf('\n') >= 0
                    || content.length() > 4096) {
                throw new IllegalArgumentException("HTTP header is invalid or reserved: " + name);
            }
        }
    }

    private String requiredString(Object value, String name) {
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return ((String) value).trim();
    }

    private static final class EntityRequest extends HttpEntityEnclosingRequestBase {

        private final String method;

        private EntityRequest(String method, URI uri) {
            this.method = method;
            setURI(uri);
        }

        @Override
        public String getMethod() {
            return method;
        }
    }

    private void drainBounded(InputStream stream) throws IOException {
        try (InputStream input = stream; ByteArrayOutputStream captured = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while (captured.size() < MAX_RESPONSE_BYTES && (count = input.read(buffer)) != -1) {
                int remaining = MAX_RESPONSE_BYTES - captured.size();
                captured.write(buffer, 0, Math.min(remaining, count));
            }
        }
    }
}