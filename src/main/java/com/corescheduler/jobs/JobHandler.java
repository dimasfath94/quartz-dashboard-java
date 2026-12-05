package com.corescheduler.jobs;

import java.util.Map;

public interface JobHandler {

    String getType();

    default void validate(Map<String, Object> parameters) {
    }

    void execute(Map<String, Object> parameters, String scheduleId) throws Exception;
}
