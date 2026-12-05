package com.corescheduler.api;

import com.corescheduler.service.ExecutionHistoryService;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/v1/status")
public class SchedulerStatusController {

    private final Scheduler scheduler;
    private final ExecutionHistoryService executionHistoryService;

    public SchedulerStatusController(Scheduler scheduler, ExecutionHistoryService executionHistoryService) {
        this.scheduler = scheduler;
        this.executionHistoryService = executionHistoryService;
    }

    @GetMapping
    public SchedulerStatusResponse getStatus() throws SchedulerException {
        boolean shutdown = scheduler.isShutdown();
        boolean standby = !shutdown && scheduler.isInStandbyMode();
        boolean running = scheduler.isStarted() && !shutdown && !standby;
        String status = shutdown ? "STOPPED" : standby ? "STANDBY" : running ? "RUNNING" : "STARTING";
        int currentlyExecutingJobs = scheduler.getCurrentlyExecutingJobs().size();
        List<ExecutionHistoryService.ActiveExecution> activeExecutions =
                executionHistoryService.findActiveExecutions();
        List<ActiveExecutionResponse> responseExecutions =
                new ArrayList<ActiveExecutionResponse>(activeExecutions.size());
        for (ExecutionHistoryService.ActiveExecution execution : activeExecutions) {
            responseExecutions.add(new ActiveExecutionResponse(
                    execution.getExecutionId(),
                    execution.getScheduleId(),
                    execution.getScheduleName(),
                    execution.getHandlerType(),
                    execution.getStartedAt(),
                    execution.getStatus(),
                    execution.getElapsedMillis()));
        }
        return new SchedulerStatusResponse(
                status,
                running,
                currentlyExecutingJobs,
                responseExecutions,
                scheduler.getSchedulerName(),
                scheduler.getSchedulerInstanceId(),
                Instant.now());
    }
}
