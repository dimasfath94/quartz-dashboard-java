package com.corescheduler.api;

import com.corescheduler.domain.MisfirePolicy;
import com.corescheduler.domain.ScheduleType;
import com.corescheduler.jobs.LogJobHandler;
import com.corescheduler.jobs.HttpJobHandler;
import com.corescheduler.jobs.JdbcJobHandler;
import com.corescheduler.jobs.ProcessJobHandler;
import com.corescheduler.auth.LdapAuthenticationClient;
import com.corescheduler.config.runtime.RuntimeSettingsUpdateRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Arrays;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.net.InetSocketAddress;
import java.time.temporal.TemporalAdjusters;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:scheduler-test;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "core-scheduler.credentials.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
        "core-scheduler.executors.require-login=false",
        "core-scheduler.executors.http.allowed-hosts=localhost,127.0.0.1",
        "core-scheduler.executors.jdbc.allowed-url-prefixes=jdbc:h2:mem:"
})
@AutoConfigureMockMvc
class ScheduleControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.corescheduler.jobs.JobCredentialService jobCredentialService;

    @Autowired
    private HttpJobHandler httpJobHandler;

    @Autowired
    private JdbcJobHandler jdbcJobHandler;

    @SpyBean
    private LogJobHandler logJobHandler;

    @MockBean
    private LdapAuthenticationClient ldapAuthenticationClient;

    @BeforeEach
    void clearSchedules() throws Exception {
        scheduler.clear();
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "false", "isLogin");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "", "loginApiUrl");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "Core Scheduler", "uiTitle");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "UTC", "defaultTimeZone");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "FIRE_NOW", "defaultMisfirePolicy");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "10", "quartzThreadCount");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "5", "quartzThreadPriority");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "false", "quartzClustered");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "15000", "quartzClusterCheckinInterval");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "60000", "quartzMisfireThreshold");
    }

    @Test
    void servesApiDocumentationAndProtectsItWhenLoginIsRequired() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title", is("Core Scheduler API")));
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Swagger UI")));
        mockMvc.perform(get("/swagger-ui/swagger-initializer.js"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("requestInterceptor")))
                .andExpect(content().string(containsString("X-XSRF-TOKEN")));
        mockMvc.perform(get("/scalar"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/webjars/scalar__api-reference/1.31.6")));
        mockMvc.perform(get("/webjars/scalar__api-reference/1.31.6/dist/browser/standalone.js"))
                .andExpect(status().isOk());

        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "true", "isLogin");

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/scalar"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void createsPausesResumesUpdatesAndDeletesSchedule() throws Exception {
        ScheduleRequest request = request();
        String created = mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type", is("CRON")))
                .andExpect(jsonPath("$.state", is("NORMAL")))
                .andExpect(jsonPath("$.parameters.message", is("test")))
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(created).get("id").asText();

        mockMvc.perform(post("/api/v1/schedules/{id}/pause", id).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state", is("PAUSED")));

        mockMvc.perform(post("/api/v1/schedules/{id}/resume", id).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state", is("NORMAL")));

        request.setName("updated-task");
        mockMvc.perform(put("/api/v1/schedules/{id}", id).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("updated-task")));

        mockMvc.perform(get("/api/v1/schedules/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("updated-task")));

        mockMvc.perform(delete("/api/v1/schedules/{id}", id).with(csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/schedules/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidCronAndUnregisteredJobTypes() throws Exception {
        ScheduleRequest invalidCron = request();
        invalidCron.setCronExpression("not-a-cron");
        mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(invalidCron)))
                .andExpect(status().isBadRequest());

        ScheduleRequest unregistered = request();
        unregistered.setJobType("shell");
        mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(unregistered)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createsSimpleAndOneTimeSchedulesWithBusinessCalendar() throws Exception {
        ScheduleRequest simple = request();
        simple.setType(ScheduleType.SIMPLE);
        simple.setCronExpression(null);
        simple.setIntervalMillis(Long.valueOf(60000));
        simple.setRepeatCount(Integer.valueOf(2));
        simple.setExcludeWeekends(true);
        simple.setExcludedDates(Arrays.asList(LocalDate.of(2026, 12, 25)));
        simple.setStartAt(LocalDate.now(ZoneOffset.UTC)
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .atTime(12, 0)
                .atOffset(ZoneOffset.UTC));
        mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(simple)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type", is("SIMPLE")))
                .andExpect(jsonPath("$.excludeWeekends", is(true)))
                .andExpect(jsonPath("$.excludedDates[0]", is("2026-12-25")));

        ScheduleRequest once = request();
        once.setType(ScheduleType.ONCE);
        once.setCronExpression(null);
        once.setStartAt(OffsetDateTime.now().plusMinutes(10));
        mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(once)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type", is("ONCE")))
                .andExpect(jsonPath("$.startAt").isNotEmpty());

        ScheduleRequest repeating = request();
        repeating.setType(ScheduleType.SIMPLE);
        repeating.setCronExpression(null);
        repeating.setIntervalMillis(Long.valueOf(5000));
        repeating.setRepeatForever(true);
        mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(repeating)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.repeatForever", is(true)))
                .andExpect(jsonPath("$.repeatCount", is(-1)));
    }

    @Test
    void allowsApiClientsWithoutCsrfOnlyWhenLoginIsDisabled() throws Exception {
        JobRequest request = new JobRequest();
        request.setName("api-client-job");
        request.setGroupName("DEFAULT");
        request.setJobType("log");
        request.setParameters(Collections.<String, Object>singletonMap("message", "api call"));
        byte[] body = objectMapper.writeValueAsBytes(request);

        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "true", "isLogin");
        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void managesIndependentPersistentTriggersForOneJob() throws Exception {
        JobRequest jobRequest = new JobRequest();
        jobRequest.setName("db-backup");
        jobRequest.setGroupName("Maintenance");
        jobRequest.setJobType("log");
        jobRequest.setParameters(Collections.<String, Object>singletonMap("message", "test"));
        String createdJob = mockMvc.perform(post("/api/v1/jobs").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(jobRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.state", is("UNSCHEDULED")))
                .andExpect(jsonPath("$.triggers.length()", is(0)))
                .andReturn().getResponse().getContentAsString();
        String jobId = objectMapper.readTree(createdJob).get("id").asText();

        JobRequest anotherJob = new JobRequest();
        anotherJob.setName("email-sender");
        anotherJob.setGroupName("Domain");
        anotherJob.setJobType("log");
        anotherJob.setParameters(Collections.<String, Object>singletonMap("message", "email"));
        String anotherJobResponse = mockMvc.perform(post("/api/v1/jobs").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(anotherJob)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String anotherJobId = objectMapper.readTree(anotherJobResponse).get("id").asText();
        TriggerRequest domainTrigger = new TriggerRequest();
        domainTrigger.setName("weekly-email");
        domainTrigger.setType(ScheduleType.CRON);
        domainTrigger.setCronExpression("0 0 0 1 1 ? 2099");
        domainTrigger.setTimeZoneId("UTC");
        domainTrigger.setMisfirePolicy(MisfirePolicy.DO_NOTHING);
        mockMvc.perform(post("/api/v1/jobs/{id}/triggers", anotherJobId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(domainTrigger)))
                .andExpect(status().isCreated());

        TriggerRequest firstTrigger = new TriggerRequest();
        firstTrigger.setName("nightly-cron");
        firstTrigger.setType(ScheduleType.CRON);
        firstTrigger.setCronExpression("0 0 0 1 1 ? 2099");
        firstTrigger.setTimeZoneId("UTC");
        firstTrigger.setMisfirePolicy(MisfirePolicy.DO_NOTHING);
        mockMvc.perform(post("/api/v1/jobs/{id}/triggers", jobId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(firstTrigger)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name", is("nightly-cron")))
                .andExpect(jsonPath("$.type", is("CRON")));

        TriggerRequest additionalTrigger = new TriggerRequest();
        additionalTrigger.setName("short-interval");
        additionalTrigger.setType(ScheduleType.SIMPLE);
        additionalTrigger.setIntervalMillis(Long.valueOf(30000));
        additionalTrigger.setRepeatForever(true);
        additionalTrigger.setTimeZoneId("UTC");
        additionalTrigger.setMisfirePolicy(MisfirePolicy.FIRE_NOW);
        String createdTrigger = mockMvc.perform(post("/api/v1/jobs/{id}/triggers", jobId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(additionalTrigger)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name", is("short-interval")))
                .andExpect(jsonPath("$.type", is("SIMPLE")))
                .andReturn().getResponse().getContentAsString();
        String triggerId = objectMapper.readTree(createdTrigger).get("id").asText();

        String jobResponse = mockMvc.perform(get("/api/v1/jobs/{id}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("db-backup")))
                .andExpect(jsonPath("$.groupName", is("Maintenance")))
                .andExpect(jsonPath("$.jobType", is("log")))
                .andExpect(jsonPath("$.cronExpression").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode jobNode = objectMapper.readTree(jobResponse);
        org.junit.jupiter.api.Assertions.assertEquals(2, jobNode.path("triggers").size());
        com.fasterxml.jackson.databind.JsonNode initialTrigger = findTrigger(jobNode, "nightly-cron");
        com.fasterxml.jackson.databind.JsonNode intervalTrigger = findTrigger(jobNode, "short-interval");
        org.junit.jupiter.api.Assertions.assertEquals("CRON", initialTrigger.path("type").asText());
        org.junit.jupiter.api.Assertions.assertEquals("SIMPLE", intervalTrigger.path("type").asText());
        org.junit.jupiter.api.Assertions.assertEquals(30000L, intervalTrigger.path("intervalMillis").asLong());
        String allJobs = mockMvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(2, objectMapper.readTree(allJobs).size());
        org.junit.jupiter.api.Assertions.assertEquals(
                "Domain", findJob(objectMapper.readTree(allJobs), anotherJobId).path("groupName").asText());

        mockMvc.perform(post("/api/v1/jobs/{id}/triggers/{triggerId}/pause", jobId, triggerId)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state", is("PAUSED")));
        String partiallyPaused = mockMvc.perform(get("/api/v1/jobs/{id}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state", is("NORMAL")))
                .andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals("PAUSED",
                findTrigger(objectMapper.readTree(partiallyPaused), "short-interval").path("state").asText());

        mockMvc.perform(post("/api/v1/jobs/{id}/triggers/{triggerId}/resume", jobId, triggerId)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state", is("NORMAL")));
        additionalTrigger.setIntervalMillis(Long.valueOf(60000));
        mockMvc.perform(put("/api/v1/jobs/{id}/triggers/{triggerId}", jobId, triggerId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(additionalTrigger)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intervalMillis", is(60000)));
        mockMvc.perform(delete("/api/v1/jobs/{id}/triggers/{triggerId}", jobId, triggerId)
                        .with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/jobs/{id}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.triggers.length()", is(1)))
                .andExpect(jsonPath("$.triggers[0].name", is("nightly-cron")));

        mockMvc.perform(post("/api/v1/jobs/{id}/run-now", jobId).with(csrf()))
                .andExpect(status().isAccepted());
        verify(logJobHandler, timeout(5000).atLeastOnce())
                .execute(argThat(parameters -> "test".equals(parameters.get("message"))),
                        org.mockito.ArgumentMatchers.anyString());
        mockMvc.perform(get("/api/v1/jobs/{id}/triggers", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1)));
        JobRequest jobUpdate = new JobRequest();
        jobUpdate.setName("db-backup-updated");
        jobUpdate.setGroupName("Maintenance");
        jobUpdate.setJobType("log");
        jobUpdate.setParameters(Collections.<String, Object>singletonMap("message", "updated"));
        mockMvc.perform(put("/api/v1/jobs/{id}", jobId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(jobUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("db-backup-updated")))
                .andExpect(jsonPath("$.triggers.length()", is(1)));
    }

    @Test
    void rejectsSchedulesThatCannotFireWithinTheirCalendarWindow() throws Exception {
        ScheduleRequest request = request();
        request.setType(ScheduleType.SIMPLE);
        request.setCronExpression(null);
        request.setIntervalMillis(Long.valueOf(60000));
        request.setRepeatCount(Integer.valueOf(1));
        request.setExcludeWeekends(true);
        request.setStartAt(LocalDate.now(ZoneOffset.UTC)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))
                .atStartOfDay()
                .atOffset(ZoneOffset.UTC));

        mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void initializesQuartzClusterLockRows() throws Exception {
        Integer lockCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM QRTZ_LOCKS WHERE SCHED_NAME = ?",
                Integer.class,
                "CoreScheduler");

        org.junit.jupiter.api.Assertions.assertEquals(Integer.valueOf(2), lockCount);
        org.junit.jupiter.api.Assertions.assertEquals(10, scheduler.getMetaData().getThreadPoolSize());
        org.junit.jupiter.api.Assertions.assertFalse(scheduler.getMetaData().isJobStoreClustered());
    }

    @Test
    void h2CreatesTheCompleteSchemaAndRunsFlywayAutomatically() {
        Integer quartzTableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME LIKE 'QRTZ_%'",
                Integer.class);
        Integer migrationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM \"flyway_schema_history\" "
                        + "WHERE \"success\" = TRUE AND \"version\" IS NOT NULL",
                Integer.class);
        Integer runtimeSettingCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM CORE_SCHEDULER_CONFIG",
                Integer.class);
        Integer executionHistoryTableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME = 'CORE_SCHEDULER_EXECUTION'",
                Integer.class);

        org.junit.jupiter.api.Assertions.assertEquals(Integer.valueOf(11), quartzTableCount);
        org.junit.jupiter.api.Assertions.assertEquals(Integer.valueOf(8), migrationCount);
        org.junit.jupiter.api.Assertions.assertEquals(Integer.valueOf(10), runtimeSettingCount);
        org.junit.jupiter.api.Assertions.assertEquals(Integer.valueOf(1), executionHistoryTableCount);
        Integer credentialsTableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME = 'CORE_SCHEDULER_JOB_CREDENTIAL'",
                Integer.class);
        org.junit.jupiter.api.Assertions.assertEquals(Integer.valueOf(1), credentialsTableCount);
    }

    @Test
    void storesCredentialsEncryptedAndDoesNotReturnThemWhenEditing() throws Exception {
        ScheduleRequest request = request();
        request.setParameters(new java.util.HashMap<String, Object>(request.getParameters()));
        request.setJobType("jdbc");
        request.getParameters().put("jdbcUrl", "jdbc:h2:mem:scheduler-test;DB_CLOSE_DELAY=-1");
        request.getParameters().put("mode", "query");
        request.getParameters().put("sql", "SELECT 1");
        request.getParameters().put("sqlParameters", Collections.emptyList());
        java.util.Map<String, String> credentials = new java.util.HashMap<String, String>();
        credentials.put("username", "database-user");
        credentials.put("password", "private-password");
        request.getParameters().put("credentials", credentials);
        String created = mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parameters.credentials").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(created).get("id").asText();

        org.junit.jupiter.api.Assertions.assertEquals("private-password",
                jobCredentialService.load(id).get("password"));
        byte[] encrypted = jdbcTemplate.queryForObject(
                "SELECT ENCRYPTED_CREDENTIALS FROM CORE_SCHEDULER_JOB_CREDENTIAL WHERE SCHEDULE_ID = ?",
                byte[].class,
                id);
        org.junit.jupiter.api.Assertions.assertFalse(
                new String(encrypted, java.nio.charset.StandardCharsets.ISO_8859_1)
                        .contains("private-password"));

        mockMvc.perform(get("/api/v1/schedules/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parameters.credentials").doesNotExist());
        ScheduleRequest edited = request();
        edited.setJobType("jdbc");
        edited.setParameters(new java.util.HashMap<String, Object>(edited.getParameters()));
        edited.getParameters().put("jdbcUrl", "jdbc:h2:mem:scheduler-test;DB_CLOSE_DELAY=-1");
        edited.getParameters().put("mode", "query");
        edited.getParameters().put("sql", "SELECT 1");
        edited.getParameters().put("sqlParameters", Collections.emptyList());
        mockMvc.perform(put("/api/v1/schedules/{id}", id).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(edited)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parameters.credentials").doesNotExist());
        org.junit.jupiter.api.Assertions.assertEquals("private-password",
                jobCredentialService.load(id).get("password"));
    }

    @Test
    void executesParameterizedJdbcQuery() throws Exception {
        java.util.Map<String, Object> parameters = new java.util.HashMap<String, Object>();
        parameters.put("jdbcUrl", "jdbc:h2:mem:scheduler-test;DB_CLOSE_DELAY=-1");
        parameters.put("mode", "query");
        parameters.put("sql", "SELECT ?");
        parameters.put("sqlParameters", Collections.singletonList(Integer.valueOf(42)));
        jobCredentialService.saveIfPresent("missing-credentials",
                Collections.singletonMap("username", "sa"));
        jdbcJobHandler.execute(parameters, "missing-credentials");
    }

    @Test
    void executesHttpRequestOnlyToConfiguredHost() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<String> requestBody =
                new java.util.concurrent.atomic.AtomicReference<String>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/jobs/run", exchange -> {
            byte[] body = org.springframework.util.StreamUtils.copyToByteArray(exchange.getRequestBody());
            requestBody.set(new String(body, StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        try {
            java.util.Map<String, Object> parameters = new java.util.HashMap<String, Object>();
            parameters.put("url", "http://127.0.0.1:" + server.getAddress().getPort() + "/jobs/run");
            parameters.put("method", "POST");
            parameters.put("body", "{\"run\":true}");
            httpJobHandler.execute(parameters, "missing-credentials");
            org.junit.jupiter.api.Assertions.assertEquals("{\"run\":true}", requestBody.get());

            parameters.put("url", "http://not-allowlisted.example/jobs/run");
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class, () -> httpJobHandler.validate(parameters));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void executesCommonHttpMethodsWithStructuredQueryParametersAndApiKey() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<String> requestMethod =
                new java.util.concurrent.atomic.AtomicReference<String>();
        final java.util.concurrent.atomic.AtomicReference<String> requestQuery =
                new java.util.concurrent.atomic.AtomicReference<String>();
        final java.util.concurrent.atomic.AtomicReference<String> requestBody =
                new java.util.concurrent.atomic.AtomicReference<String>();
        final java.util.concurrent.atomic.AtomicReference<String> apiKeyHeader =
                new java.util.concurrent.atomic.AtomicReference<String>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/jobs/run", exchange -> {
            requestMethod.set(exchange.getRequestMethod());
            requestQuery.set(exchange.getRequestURI().getRawQuery());
            requestBody.set(new String(
                    org.springframework.util.StreamUtils.copyToByteArray(exchange.getRequestBody()),
                    StandardCharsets.UTF_8));
            apiKeyHeader.set(exchange.getRequestHeaders().getFirst("X-Client-Key"));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/jobs/run?tenant=test";
            Map<String, String> storedCredentials =
                    Collections.singletonMap("apiKey", "private-api-key");
            jobCredentialService.saveIfPresent("http-methods", storedCredentials);

            for (String method : Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS")) {
                Map<String, Object> parameters = new HashMap<String, Object>();
                parameters.put("url", url);
                parameters.put("method", method);
                Map<String, Object> queryParams = new java.util.LinkedHashMap<String, Object>();
                queryParams.put("tag", "report & month");
                queryParams.put("mode", Arrays.asList("one", "two"));
                parameters.put("queryParams", queryParams);
                parameters.put("apiKeyHeader", "X-Client-Key");
                if (!Arrays.asList("GET", "HEAD", "OPTIONS").contains(method)) {
                    parameters.put("body", "payload-" + method);
                }

                httpJobHandler.execute(parameters, "http-methods");

                org.junit.jupiter.api.Assertions.assertEquals(method, requestMethod.get());
                String decodedQuery = java.net.URLDecoder.decode(
                        requestQuery.get(), StandardCharsets.UTF_8.name());
                org.junit.jupiter.api.Assertions.assertTrue(decodedQuery.contains("tenant=test"));
                org.junit.jupiter.api.Assertions.assertTrue(decodedQuery.contains("tag=report & month"));
                org.junit.jupiter.api.Assertions.assertTrue(decodedQuery.contains("mode=one"));
                org.junit.jupiter.api.Assertions.assertTrue(decodedQuery.contains("mode=two"));
                org.junit.jupiter.api.Assertions.assertEquals("private-api-key", apiKeyHeader.get());
                org.junit.jupiter.api.Assertions.assertEquals(
                        Arrays.asList("GET", "HEAD", "OPTIONS").contains(method)
                                ? "" : "payload-" + method,
                        requestBody.get());
            }

            Map<String, Object> sensitiveQuery = new HashMap<String, Object>();
            sensitiveQuery.put("url", url);
            sensitiveQuery.put("method", "GET");
            sensitiveQuery.put("queryParams", Collections.singletonMap("apiKey", "not-allowed"));
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class, () -> httpJobHandler.validate(sensitiveQuery));
        } finally {
            server.stop(0);
            jobCredentialService.delete("http-methods");
        }
    }

    @Test
    void storesApiKeyCredentialsEncryptedAndDoesNotReturnThem() throws Exception {
        final String secret = "private-api-key";
        ScheduleRequest request = request();
        request.setJobType("http");
        Map<String, Object> parameters = new HashMap<String, Object>();
        parameters.put("url", "http://127.0.0.1:8080/jobs/run");
        parameters.put("method", "GET");
        parameters.put("apiKeyHeader", "X-Client-Key");
        parameters.put("credentials", Collections.singletonMap("apiKey", secret));
        request.setParameters(parameters);

        String created = mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parameters.credentials").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(created).get("id").asText();

        org.junit.jupiter.api.Assertions.assertEquals(secret, jobCredentialService.load(id).get("apiKey"));
        byte[] encrypted = jdbcTemplate.queryForObject(
                "SELECT ENCRYPTED_CREDENTIALS FROM CORE_SCHEDULER_JOB_CREDENTIAL WHERE SCHEDULE_ID = ?",
                byte[].class,
                id);
        org.junit.jupiter.api.Assertions.assertFalse(
                new String(encrypted, StandardCharsets.ISO_8859_1).contains(secret));
        mockMvc.perform(get("/api/v1/schedules/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parameters.credentials").doesNotExist());
    }

    @Test
    void executesProcessFromConfiguredRootWithoutUsingShell() throws Exception {
        String executableName = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        Path executable = Paths.get(System.getProperty("java.home"), "bin", executableName).toRealPath();
        ProcessJobHandler handler = new ProcessJobHandler(executable.getParent().toString(), 10);
        java.util.Map<String, Object> parameters = new java.util.HashMap<String, Object>();
        parameters.put("executable", executable.toString());
        parameters.put("arguments", Collections.singletonList("-version"));
        parameters.put("timeoutSeconds", Integer.valueOf(10));
        handler.execute(parameters, "process-test");
    }

    @Test
    void reportsLiveQuartzSchedulerStatus() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO CORE_SCHEDULER_EXECUTION "
                        + "(EXECUTION_ID, SCHEDULE_ID, SCHEDULE_NAME, HANDLER_TYPE, "
                        + "STARTED_AT_EPOCH_MILLIS, STATUS) VALUES (?, ?, ?, ?, ?, ?)",
                "queued-execution",
                "queued-job",
                "Queued job",
                "log",
                Long.valueOf(System.currentTimeMillis()),
                "QUEUED");
        mockMvc.perform(get("/api/v1/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("RUNNING")))
                .andExpect(jsonPath("$.running", is(true)))
                .andExpect(jsonPath("$.schedulerName", is("CoreScheduler")))
                .andExpect(jsonPath("$.checkedAt").isNotEmpty())
                .andExpect(jsonPath("$.activeExecutions.length()", is(0)));
    }

    @Test
    void executesOnlyRegisteredHandlers() throws Exception {
        String created = mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(created).get("id").asText();

        mockMvc.perform(post("/api/v1/schedules/{id}/trigger", id).with(csrf()))
                .andExpect(status().isAccepted());

        verify(logJobHandler, timeout(5000).atLeastOnce())
                .execute(argThat(parameters -> "test".equals(parameters.get("message"))),
                        org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void acceptsRepeatedRunNowRequestsForTheSameSchedule() throws Exception {
        final CountDownLatch startedJobs = new CountDownLatch(10);
        final CountDownLatch completedJobs = new CountDownLatch(10);
        final CountDownLatch releaseJobs = new CountDownLatch(1);
        doAnswer(invocation -> {
            startedJobs.countDown();
            try {
                if (!releaseJobs.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting for overlapping job execution");
                }
                return null;
            } finally {
                completedJobs.countDown();
            }
        }).when(logJobHandler).execute(anyMap(), org.mockito.ArgumentMatchers.anyString());

        String id = createSchedule(request());

        try {
            for (int requestNumber = 0; requestNumber < 10; requestNumber++) {
                mockMvc.perform(post("/api/v1/jobs/{id}/run-now", id).with(csrf()))
                        .andExpect(status().isAccepted());
            }

            org.junit.jupiter.api.Assertions.assertTrue(
                    startedJobs.await(10, TimeUnit.SECONDS),
                    "All ten repeated manual triggers for one schedule should start");
            mockMvc.perform(get("/api/v1/status"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currentlyExecutingJobs", is(10)))
                    .andExpect(jsonPath("$.activeExecutions.length()", is(10)))
                    .andExpect(jsonPath("$.activeExecutions[0].scheduleId", is(id)))
                    .andExpect(jsonPath("$.activeExecutions[1].scheduleId", is(id)))
                    .andExpect(jsonPath("$.activeExecutions[2].scheduleId", is(id)))
                    .andExpect(jsonPath("$.activeExecutions[0].status", is("RUNNING")));
        } finally {
            releaseJobs.countDown();
        }

        org.junit.jupiter.api.Assertions.assertTrue(
                completedJobs.await(10, TimeUnit.SECONDS),
                "All repeated job executions should finish before the test exits");
        verify(logJobHandler, timeout(5000).times(10))
                .execute(argThat(parameters -> "test".equals(parameters.get("message"))),
                        org.mockito.ArgumentMatchers.anyString());
        mockMvc.perform(get("/api/v1/schedules/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastRunAt").isNotEmpty())
                .andExpect(jsonPath("$.lastRunDurationMillis").isNumber())
                .andExpect(jsonPath("$.lastRunStatus", is("SUCCEEDED")));
        awaitNoActiveExecutions();
    }

    @Test
    void executesDifferentSchedulesConcurrently() throws Exception {
        final CountDownLatch startedJobs = new CountDownLatch(2);
        final CountDownLatch completedJobs = new CountDownLatch(2);
        final CountDownLatch releaseJobs = new CountDownLatch(1);
        doAnswer(invocation -> {
            startedJobs.countDown();
            try {
                if (!releaseJobs.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting for concurrent job execution");
                }
                return null;
            } finally {
                completedJobs.countDown();
            }
        }).when(logJobHandler).execute(anyMap(), org.mockito.ArgumentMatchers.anyString());

        ScheduleRequest firstRequest = request();
        firstRequest.setName("parallel-job-one");
        ScheduleRequest secondRequest = request();
        secondRequest.setName("parallel-job-two");
        String firstId = createSchedule(firstRequest);
        String secondId = createSchedule(secondRequest);

        try {
            mockMvc.perform(post("/api/v1/schedules/{id}/trigger", firstId).with(csrf()))
                    .andExpect(status().isAccepted());
            mockMvc.perform(post("/api/v1/schedules/{id}/trigger", secondId).with(csrf()))
                    .andExpect(status().isAccepted());

            org.junit.jupiter.api.Assertions.assertTrue(
                    startedJobs.await(5, TimeUnit.SECONDS),
                    "Different Quartz jobs should be able to execute at the same time");
        } finally {
            releaseJobs.countDown();
        }
        org.junit.jupiter.api.Assertions.assertTrue(
                completedJobs.await(5, TimeUnit.SECONDS),
                "Both concurrent job executions should finish before the test exits");
    }

    @Test
    void loginToggleProtectsApiAndExternalBearerStaysInServerSession() throws Exception {
        mockMvc.perform(get("/api/v1/schedules"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/settings"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Runtime settings")));

        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "https://identity.example.com/api/login", "loginApiUrl");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "true", "isLogin");

        mockMvc.perform(get("/api/v1/schedules"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/settings"))
                .andExpect(status().is3xxRedirection());

        when(ldapAuthenticationClient.authenticate("dimas", "secret-password"))
                .thenReturn("directory-access-token");
        String loginJson = "{\"username\":\"dimas\",\"password\":\"secret-password\"}";
        org.springframework.test.web.servlet.MvcResult loginResult = mockMvc.perform(
                        post("/api/v1/auth/login").with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(loginJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated", is(true)))
                .andReturn();

        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        org.junit.jupiter.api.Assertions.assertNotNull(session);
        org.junit.jupiter.api.Assertions.assertEquals(
                "directory-access-token",
                session.getAttribute("scheduler.bearerToken"));

        mockMvc.perform(get("/api/v1/schedules").session(session))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loginApiUrl",
                        is("https://identity.example.com/api/login")));
        mockMvc.perform(get("/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Runtime settings")));
        verify(ldapAuthenticationClient).authenticate("dimas", "secret-password");
    }

    @Test
    void runtimeSettingsSupplyScheduleDefaults() throws Exception {
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "Asia/Jakarta", "defaultTimeZone");
        jdbcTemplate.update("UPDATE CORE_SCHEDULER_CONFIG SET CONFIG_VALUE = ? WHERE CONFIG_KEY = ?",
                "DO_NOTHING", "defaultMisfirePolicy");
        ScheduleRequest request = request();
        request.setTimeZoneId(null);
        request.setMisfirePolicy(null);

        mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.timeZoneId", is("Asia/Jakarta")))
                .andExpect(jsonPath("$.misfirePolicy", is("DO_NOTHING")));
    }

    @Test
    void runtimeSettingsCanUpdateQuartzBootstrapValuesForNextRestart() throws Exception {
        RuntimeSettingsUpdateRequest update = new RuntimeSettingsUpdateRequest();
        update.setLoginRequired(false);
        update.setLoginApiUrl("");
        update.setUiTitle("Operations Scheduler");
        update.setDefaultTimeZone("Asia/Jakarta");
        update.setDefaultMisfirePolicy(MisfirePolicy.DO_NOTHING);
        update.setQuartzThreadCount(Integer.valueOf(24));
        update.setQuartzThreadPriority(Integer.valueOf(6));
        update.setQuartzClustered(Boolean.FALSE);
        update.setQuartzClusterCheckinInterval(Long.valueOf(30000));
        update.setQuartzMisfireThreshold(Long.valueOf(90000));

        mockMvc.perform(put("/api/v1/settings").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.uiTitle", is("Operations Scheduler")))
                .andExpect(jsonPath("$.quartzThreadCount", is(24)))
                .andExpect(jsonPath("$.quartzThreadPriority", is(6)))
                .andExpect(jsonPath("$.quartzClusterCheckinInterval", is(30000)))
                .andExpect(jsonPath("$.quartzMisfireThreshold", is(90000)));

        org.junit.jupiter.api.Assertions.assertEquals(
                10, scheduler.getMetaData().getThreadPoolSize(),
                "Quartz startup settings take effect after application restart");
    }

    private ScheduleRequest request() {
        ScheduleRequest request = new ScheduleRequest();
        request.setName("integration-test");
        request.setGroupName("tests");
        request.setJobType("log");
        request.setType(ScheduleType.CRON);
        request.setCronExpression("0 0 0 1 1 ? 2099");
        request.setTimeZoneId("UTC");
        request.setMisfirePolicy(MisfirePolicy.DO_NOTHING);
        request.setParameters(Collections.<String, Object>singletonMap("message", "test"));
        return request;
    }

    private void awaitNoActiveExecutions() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            String response = mockMvc.perform(get("/api/v1/status"))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString();
            if (objectMapper.readTree(response).path("activeExecutions").size() == 0) {
                return;
            }
            Thread.sleep(25L);
        }
        org.junit.jupiter.api.Assertions.fail("Completed executions should no longer be listed as active");
    }

    private String createSchedule(ScheduleRequest scheduleRequest) throws Exception {
        String response = mockMvc.perform(post("/api/v1/schedules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(scheduleRequest)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(response).get("id").asText();
    }

    private com.fasterxml.jackson.databind.JsonNode findTrigger(
            com.fasterxml.jackson.databind.JsonNode job, String name) {
        for (com.fasterxml.jackson.databind.JsonNode trigger : job.path("triggers")) {
            if (name.equals(trigger.path("name").asText())) {
                return trigger;
            }
        }
        org.junit.jupiter.api.Assertions.fail("Missing trigger " + name);
        return objectMapper.createObjectNode();
    }

    private com.fasterxml.jackson.databind.JsonNode findJob(
            com.fasterxml.jackson.databind.JsonNode jobs, String id) {
        for (com.fasterxml.jackson.databind.JsonNode job : jobs) {
            if (id.equals(job.path("id").asText())) {
                return job;
            }
        }
        org.junit.jupiter.api.Assertions.fail("Missing job " + id);
        return objectMapper.createObjectNode();
    }
}
