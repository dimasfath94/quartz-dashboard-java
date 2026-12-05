package com.corescheduler.api;

import com.corescheduler.service.ScheduleService;
import org.quartz.SchedulerException;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import javax.validation.Valid;
import java.net.URI;
import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {

    private final ScheduleService scheduleService;

    public JobController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @PostMapping
    public ResponseEntity<JobResponse> create(@Valid @RequestBody JobRequest request)
            throws SchedulerException {
        JobResponse created = scheduleService.createJob(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.getId())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    public List<JobResponse> list() throws SchedulerException {
        return scheduleService.listJobs();
    }

    @GetMapping("/{id}")
    public JobResponse get(@PathVariable String id) throws SchedulerException {
        return scheduleService.getJob(id);
    }

    @PutMapping("/{id}")
    public JobResponse update(
            @PathVariable String id, @Valid @RequestBody JobRequest request) throws SchedulerException {
        return scheduleService.updateJob(id, request);
    }

    @PostMapping("/{id}/pause")
    public JobResponse pause(@PathVariable String id) throws SchedulerException {
        return scheduleService.pauseJob(id);
    }

    @PostMapping("/{id}/resume")
    public JobResponse resume(@PathVariable String id) throws SchedulerException {
        return scheduleService.resumeJob(id);
    }

    @PostMapping("/{id}/run-now")
    public ResponseEntity<Void> runNow(@PathVariable String id) throws SchedulerException {
        scheduleService.triggerNow(id);
        return ResponseEntity.accepted().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) throws SchedulerException {
        scheduleService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/triggers")
    public List<TriggerResponse> listTriggers(@PathVariable String id) throws SchedulerException {
        return scheduleService.listTriggers(id);
    }

    @PostMapping("/{id}/triggers")
    public ResponseEntity<TriggerResponse> addTrigger(
            @PathVariable String id, @Valid @RequestBody TriggerRequest request) throws SchedulerException {
        TriggerResponse created = scheduleService.addTrigger(id, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{triggerId}")
                .buildAndExpand(created.getId())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}/triggers/{triggerId}")
    public TriggerResponse updateTrigger(
            @PathVariable String id,
            @PathVariable String triggerId,
            @Valid @RequestBody TriggerRequest request) throws SchedulerException {
        return scheduleService.updateTrigger(id, triggerId, request);
    }

    @PostMapping("/{id}/triggers/{triggerId}/pause")
    public TriggerResponse pauseTrigger(
            @PathVariable String id, @PathVariable String triggerId) throws SchedulerException {
        return scheduleService.pauseTrigger(id, triggerId);
    }

    @PostMapping("/{id}/triggers/{triggerId}/resume")
    public TriggerResponse resumeTrigger(
            @PathVariable String id, @PathVariable String triggerId) throws SchedulerException {
        return scheduleService.resumeTrigger(id, triggerId);
    }

    @DeleteMapping("/{id}/triggers/{triggerId}")
    public ResponseEntity<Void> deleteTrigger(
            @PathVariable String id, @PathVariable String triggerId) throws SchedulerException {
        scheduleService.deleteTrigger(id, triggerId);
        return ResponseEntity.noContent().build();
    }
}
