package com.corescheduler.jobs;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Collections;
import java.util.Map;

public class RegisteredJob implements Job {

    private static final Logger LOGGER = LoggerFactory.getLogger(RegisteredJob.class);

    @Autowired
    private JobHandlerRegistry jobHandlerRegistry;

    @Autowired
    private ObjectMapper objectMapper;

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        String handlerType = context.getMergedJobDataMap().getString("handlerType");
        String parametersJson = context.getMergedJobDataMap().getString("parametersJson");
        String scheduleId = context.getMergedJobDataMap().getString("scheduleId");
        try {
            Map<String, Object> parameters = parametersJson == null
                    ? Collections.<String, Object>emptyMap()
                    : objectMapper.readValue(parametersJson, new TypeReference<Map<String, Object>>() { });
            jobHandlerRegistry.getRequired(handlerType).execute(parameters, scheduleId);
        } catch (Exception exception) {
            LOGGER.error("Scheduled job failed: scheduleId={}, handlerType={}", scheduleId, handlerType, exception);
            throw new JobExecutionException("Scheduled job execution failed for schedule " + scheduleId, exception);
        }
    }
}
