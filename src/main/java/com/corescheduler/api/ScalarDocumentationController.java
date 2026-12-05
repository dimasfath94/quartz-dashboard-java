package com.corescheduler.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@ConditionalOnProperty(
        name = "core-scheduler.api-docs.scalar-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class ScalarDocumentationController {

    @GetMapping("/scalar")
    public String scalar() {
        return "scalar";
    }
}
