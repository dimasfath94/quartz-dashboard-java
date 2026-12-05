package com.corescheduler.config;

import com.corescheduler.config.runtime.RuntimeSettingsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Collections;

public class RuntimeLoginFilter extends OncePerRequestFilter {

    public static final String AUTHENTICATED_SESSION_ATTRIBUTE = "scheduler.authenticated";
    public static final String BEARER_TOKEN_SESSION_ATTRIBUTE = "scheduler.bearerToken";

    private final RuntimeSettingsService runtimeSettingsService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public RuntimeLoginFilter(RuntimeSettingsService runtimeSettingsService) {
        this.runtimeSettingsService = runtimeSettingsService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals("/login")
                || path.startsWith("/assets/")
                || path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/auth/status")
                || path.equals("/api/v1/auth/logout")
                || path.equals("/actuator/health")
                || path.startsWith("/actuator/health/")
                || path.equals("/error");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!runtimeSettingsService.isLoginRequired()) {
            filterChain.doFilter(request, response);
            return;
        }

        HttpSession session = request.getSession(false);
        if (session != null
                && Boolean.TRUE.equals(session.getAttribute(AUTHENTICATED_SESSION_ATTRIBUTE))) {
            filterChain.doFilter(request, response);
            return;
        }

        if (request.getRequestURI().substring(request.getContextPath().length()).startsWith("/api/")) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(),
                    Collections.singletonMap("error", "Authentication is required"));
            return;
        }
        response.sendRedirect(request.getContextPath() + "/login");
    }
}
