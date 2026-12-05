package com.corescheduler.jobs;

import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class JobHandlerRegistry {

    private final Map<String, JobHandler> handlers;

    public JobHandlerRegistry(List<JobHandler> jobHandlers) {
        Map<String, JobHandler> registeredHandlers = new HashMap<String, JobHandler>();
        for (JobHandler handler : jobHandlers) {
            JobHandler previous = registeredHandlers.put(handler.getType(), handler);
            if (previous != null) {
                throw new IllegalStateException("Duplicate job handler type: " + handler.getType());
            }
        }
        this.handlers = Collections.unmodifiableMap(registeredHandlers);
    }

    public JobHandler getRequired(String type) {
        JobHandler handler = handlers.get(type);
        if (handler == null) {
            throw new IllegalArgumentException("Unsupported job type: " + type);
        }
        return handler;
    }

    public boolean supports(String type) {
        return handlers.containsKey(type);
    }
}
