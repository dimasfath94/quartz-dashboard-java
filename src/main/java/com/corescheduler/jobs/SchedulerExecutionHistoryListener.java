package com.corescheduler.jobs;

import com.corescheduler.service.ExecutionHistoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobListener;
import org.quartz.SchedulerException;

public class SchedulerExecutionHistoryListener implements JobListener {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(SchedulerExecutionHistoryListener.class);

    private final ExecutionHistoryService executionHistoryService;

    public SchedulerExecutionHistoryListener(ExecutionHistoryService executionHistoryService) {
        this.executionHistoryService = executionHistoryService;
    }

    @Override
    public String getName() {
        return "schedulerExecutionHistoryListener";
    }

    @Override
    public void jobToBeExecuted(JobExecutionContext context) {
        executionHistoryService.recordStart(context);
    }

    @Override
    public void jobExecutionVetoed(JobExecutionContext context) {
    }

    @Override
    public void jobWasExecuted(JobExecutionContext context, JobExecutionException jobException) {
        executionHistoryService.recordCompletion(context, jobException);
        if (context.getMergedJobDataMap().containsKey("requestedExecutionId")) {
            try {
                if (!context.getScheduler().unscheduleJob(context.getTrigger().getKey())) {
                    LOGGER.warn("Completed manual trigger was not removed: triggerKey={}",
                            context.getTrigger().getKey());
                }
            } catch (SchedulerException exception) {
                LOGGER.error("Unable to remove completed manual trigger: triggerKey={}",
                        context.getTrigger().getKey(), exception);
            }
        }
    }
}
