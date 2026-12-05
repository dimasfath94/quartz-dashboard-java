package com.corescheduler.api;

import com.corescheduler.config.RuntimeLoginFilter;
import com.corescheduler.config.runtime.RuntimeSettingsService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

@Controller
public class UiController {

    private final RuntimeSettingsService runtimeSettingsService;

    public UiController(RuntimeSettingsService runtimeSettingsService) {
        this.runtimeSettingsService = runtimeSettingsService;
    }

    @GetMapping("/")
    public String dashboard() {
        return "dashboard";
    }

    @GetMapping("/settings")
    public String settings() {
        return "settings";
    }

    @GetMapping("/login")
    public String login(HttpServletRequest request) {
        if (!runtimeSettingsService.isLoginRequired()) {
            return "redirect:/";
        }
        HttpSession session = request.getSession(false);
        if (session != null && Boolean.TRUE.equals(
                session.getAttribute(RuntimeLoginFilter.AUTHENTICATED_SESSION_ATTRIBUTE))) {
            return "redirect:/";
        }
        return "login";
    }
}
