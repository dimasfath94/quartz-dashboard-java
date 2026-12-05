package com.corescheduler.jobs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class LogJobHandler implements JobHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(LogJobHandler.class);

    @Override
    public String getType() {
        return "log";
    }

    @Override
    public void execute(Map<String, Object> parameters, String scheduleId) {
        Object message = parameters.get("message");
        LOGGER.info("Scheduled log job executed: {}", message == null ? "(no message)" : message);
    }
}
