package com.corescheduler.auth;

import com.corescheduler.config.runtime.RuntimeSettingsService;
import com.corescheduler.api.LoginRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

@Component
public class RestTemplateLdapAuthenticationClient implements LdapAuthenticationClient {

    private final RuntimeSettingsService runtimeSettingsService;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    public RestTemplateLdapAuthenticationClient(
            RuntimeSettingsService runtimeSettingsService,
            ObjectMapper objectMapper,
            RestTemplateBuilder restTemplateBuilder) {
        this.runtimeSettingsService = runtimeSettingsService;
        this.objectMapper = objectMapper;
        this.restTemplate = restTemplateBuilder
                .setConnectTimeout(Duration.ofSeconds(3))
                .setReadTimeout(Duration.ofSeconds(8))
                .build();
    }

    @Override
    public String authenticate(String username, String password) {
        if (!runtimeSettingsService.isLoginRequired()) {
            throw new ExternalAuthenticationException(
                    HttpStatus.CONFLICT, "Login is disabled in scheduler settings");
        }

        String loginApiUrl = runtimeSettingsService.getLoginApiUrl();
        if (loginApiUrl.trim().isEmpty()) {
            throw new ExternalAuthenticationException(
                    HttpStatus.SERVICE_UNAVAILABLE, "The LDAP login API URL has not been configured");
        }

        LoginRequest payload = new LoginRequest();
        payload.setUsername(username);
        payload.setPassword(password);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(java.util.Collections.singletonList(MediaType.APPLICATION_JSON));

        ResponseEntity<String> response;
        try {
            response = restTemplate.postForEntity(
                    loginApiUrl, new HttpEntity<LoginRequest>(payload, headers), String.class);
        } catch (HttpStatusCodeException exception) {
            if (exception.getStatusCode() == HttpStatus.UNAUTHORIZED
                    || exception.getStatusCode() == HttpStatus.FORBIDDEN) {
                throw new ExternalAuthenticationException(
                        HttpStatus.UNAUTHORIZED, "Invalid username or password");
            }
            throw new ExternalAuthenticationException(
                    HttpStatus.BAD_GATEWAY, "The LDAP login service returned an error");
        } catch (RestClientException exception) {
            throw new ExternalAuthenticationException(
                    HttpStatus.BAD_GATEWAY, "The LDAP login service could not be reached", exception);
        }

        String bearerToken = extractBearerToken(response.getBody());
        if (bearerToken == null && response.getHeaders().getFirst(HttpHeaders.AUTHORIZATION) != null) {
            bearerToken = response.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        }
        if (bearerToken == null || bearerToken.trim().isEmpty() || bearerToken.length() > 16384) {
            throw new ExternalAuthenticationException(
                    HttpStatus.BAD_GATEWAY, "The LDAP login service response did not contain a valid bearer token");
        }
        if (bearerToken.regionMatches(true, 0, "Bearer ", 0, 7)) {
            bearerToken = bearerToken.substring(7).trim();
        }
        if (bearerToken.isEmpty() || containsControlCharacter(bearerToken)) {
            throw new ExternalAuthenticationException(
                    HttpStatus.BAD_GATEWAY, "The LDAP login service returned an invalid bearer token");
        }
        return bearerToken;
    }

    private String extractBearerToken(String body) {
        if (body == null || body.trim().isEmpty()) {
            return null;
        }
        final JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (JsonProcessingException exception) {
            throw new ExternalAuthenticationException(
                    HttpStatus.BAD_GATEWAY, "The LDAP login service response was not valid JSON", exception);
        }
        return findToken(root, 0);
    }

    private String findToken(JsonNode node, int depth) {
        if (node == null || depth > 3) {
            return null;
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (!node.isObject()) {
            return null;
        }
        String[] tokenNames = {"access_token", "accessToken", "token", "Token", "bearerToken"};
        for (String tokenName : tokenNames) {
            JsonNode token = node.get(tokenName);
            if (token != null && token.isTextual() && !token.asText().trim().isEmpty()) {
                return token.asText();
            }
        }
        return findToken(node.get("data"), depth + 1);
    }

    private boolean containsControlCharacter(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
