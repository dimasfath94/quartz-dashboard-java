package com.corescheduler.api;

import com.corescheduler.auth.LdapAuthenticationClient;
import com.corescheduler.config.RuntimeLoginFilter;
import com.corescheduler.config.runtime.RuntimeSettingsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import javax.validation.Valid;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final RuntimeSettingsService runtimeSettingsService;
    private final LdapAuthenticationClient authenticationClient;

    public AuthController(
            RuntimeSettingsService runtimeSettingsService,
            LdapAuthenticationClient authenticationClient) {
        this.runtimeSettingsService = runtimeSettingsService;
        this.authenticationClient = authenticationClient;
    }

    @GetMapping("/status")
    public AuthStatusResponse status(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        boolean authenticated = session != null && Boolean.TRUE.equals(
                session.getAttribute(RuntimeLoginFilter.AUTHENTICATED_SESSION_ATTRIBUTE));
        return new AuthStatusResponse(runtimeSettingsService.isLoginRequired(), authenticated);
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest) {
        String bearerToken = authenticationClient.authenticate(request.getUsername(), request.getPassword());
        HttpSession existingSession = servletRequest.getSession(false);
        if (existingSession != null) {
            existingSession.invalidate();
        }
        HttpSession authenticatedSession = servletRequest.getSession(true);
        authenticatedSession.setAttribute(RuntimeLoginFilter.AUTHENTICATED_SESSION_ATTRIBUTE, Boolean.TRUE);
        authenticatedSession.setAttribute(RuntimeLoginFilter.BEARER_TOKEN_SESSION_ATTRIBUTE, bearerToken);
        return new LoginResponse(true);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.noContent().build();
    }
}
