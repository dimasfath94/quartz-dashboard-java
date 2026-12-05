package com.corescheduler.api;

import com.corescheduler.config.runtime.RuntimeSettings;
import com.corescheduler.config.runtime.RuntimeSettingsService;
import com.corescheduler.config.runtime.RuntimeSettingsUpdateRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;

@RestController
@RequestMapping("/api/v1/settings")
public class RuntimeSettingsController {

    private final RuntimeSettingsService runtimeSettingsService;

    public RuntimeSettingsController(RuntimeSettingsService runtimeSettingsService) {
        this.runtimeSettingsService = runtimeSettingsService;
    }

    @GetMapping
    public RuntimeSettings get() {
        return runtimeSettingsService.getSettings();
    }

    @PutMapping
    public RuntimeSettings update(@Valid @RequestBody RuntimeSettingsUpdateRequest request) {
        return runtimeSettingsService.update(request);
    }
}
