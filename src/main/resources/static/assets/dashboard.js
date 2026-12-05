(function () {
    "use strict";

    var schedules = [];
    var scheduleForm = document.getElementById("schedule-form");
    var api = window.schedulerApi;
    var notice = document.getElementById("notice");
    var scheduleError = document.getElementById("schedule-error");
    var typeSelect = document.getElementById("schedule-type");
    var jobTypeSelect = document.getElementById("job-type");
    var editingScheduleId = null;
    var editingTrigger = null;
    var addingTriggerToJobId = null;
    var scheduleRefreshTimeout = null;
    var parameterExamples = {
        log: '{ "message": "schedule fired" }',
        http: '{\n  "url": "https://api.example.com/jobs/run",\n  "method": "POST",\n  "body": "{\\"run\\":true}",\n  "credentials": { "token": "" }\n}',
        jdbc: '{\n  "jdbcUrl": "jdbc:postgresql://db.example.com:5432/app",\n  "mode": "query",\n  "sql": "SELECT ? AS value",\n  "sqlParameters": [1],\n  "credentials": { "username": "", "password": "" }\n}',
        process: '{\n  "executable": "C:\\\\approved\\\\runner.exe",\n  "workingDirectory": "C:\\\\approved",\n  "arguments": ["--task", "daily"]\n}'
    };
    var lastParameterExample = parameterExamples.log;

    function showNotice(message, isError) {
        notice.textContent = message;
        notice.className = isError ? "notice" : "notice notice-info";
        notice.hidden = false;
        window.setTimeout(function () { notice.hidden = true; }, 6500);
    }

    function showMessage(element, message, isError) {
        element.textContent = message;
        element.className = isError ? "form-message" : "form-message success";
        element.hidden = false;
    }

    function createAction(label, action, id, danger) {
        var button = document.createElement("button");
        button.type = "button";
        button.className = danger ? "mini-button danger" : "mini-button";
        button.textContent = label;
        button.addEventListener("click", function () { action(id); });
        return button;
    }

    function formatDate(value) {
        if (!value) {
            return "-";
        }
        var date = new Date(value);
        if (isNaN(date.getTime())) {
            return "-";
        }
        return new Intl.DateTimeFormat("en", {
            dateStyle: "medium",
            timeStyle: "short"
        }).format(date);
    }

    function renderSchedules() {
        var body = document.getElementById("schedule-rows");
        var query = document.getElementById("schedule-search").value.trim().toLowerCase();
        var filtered = schedules.filter(function (job) {
            var triggerText = (job.triggers || []).map(function (trigger) {
                return [trigger.name, trigger.type, trigger.cronExpression].join(" ");
            }).join(" ");
            return [job.name, job.groupName, job.jobType, triggerText]
                .join(" ").toLowerCase().indexOf(query) !== -1;
        });
        filtered.sort(function (left, right) {
            var groupOrder = (left.groupName || "").localeCompare(right.groupName || "");
            return groupOrder || (left.name || "").localeCompare(right.name || "");
        });
        body.replaceChildren();

        document.getElementById("total-count").textContent = String(schedules.length);
        document.getElementById("active-count").textContent = String(
            schedules.filter(function (item) {
                return (item.triggers || []).some(function (trigger) {
                    return trigger.state === "NORMAL";
                });
            }).length);
        document.getElementById("paused-count").textContent = String(
            schedules.filter(function (item) {
                return item.triggers.length > 0 && item.triggers.every(function (trigger) {
                    return trigger.state === "PAUSED";
                });
            }).length);
        document.getElementById("schedule-count").textContent =
            "Showing " + filtered.length + " of " + schedules.length + " jobs";

        if (filtered.length === 0) {
            var emptyRow = document.createElement("tr");
            var emptyCell = document.createElement("td");
            emptyCell.colSpan = 8;
            emptyCell.className = "empty-state";
            emptyCell.textContent = schedules.length === 0
                ? "No jobs yet. Create your first job below."
                : "No matching jobs or triggers.";
            emptyRow.appendChild(emptyCell);
            body.appendChild(emptyRow);
            return;
        }

        var renderedGroup = null;
        filtered.forEach(function (job) {
            if (renderedGroup !== job.groupName) {
                renderedGroup = job.groupName;
                var groupRow = document.createElement("tr");
                groupRow.className = "job-group-row";
                var groupCell = document.createElement("td");
                groupCell.colSpan = 8;
                groupCell.textContent = (job.groupName || "DEFAULT") + " · "
                    + filtered.filter(function (item) {
                        return item.groupName === job.groupName;
                    }).length + " jobs";
                groupRow.appendChild(groupCell);
                body.appendChild(groupRow);
            }

            var jobRow = document.createElement("tr");
            jobRow.className = "job-row";
            var jobCell = document.createElement("td");
            var jobName = document.createElement("span");
            jobName.className = "schedule-name";
            jobName.textContent = job.name;
            jobCell.appendChild(jobName);
            var jobMeta = document.createElement("span");
            jobMeta.className = "schedule-group";
            jobMeta.textContent = String((job.triggers || []).length) + " persistent triggers";
            jobCell.appendChild(jobMeta);

            var jobScheduleCell = document.createElement("td");
            jobScheduleCell.textContent = "JOB";
            var handlerCell = document.createElement("td");
            handlerCell.textContent = job.jobType;
            var jobState = aggregateJobState(job.triggers || []);
            var stateCell = document.createElement("td");
            stateCell.appendChild(createStatePill(jobState));
            var nextCell = document.createElement("td");
            nextCell.textContent = formatDate(job.nextFireTime);
            var lastRunCell = document.createElement("td");
            lastRunCell.textContent = formatDate(job.lastRunAt);
            if (job.lastRunStatus) {
                var runStatus = document.createElement("span");
                runStatus.className = "execution-status " + job.lastRunStatus.toLowerCase();
                runStatus.textContent = job.lastRunStatus;
                lastRunCell.appendChild(document.createElement("br"));
                lastRunCell.appendChild(runStatus);
            }
            var durationCell = document.createElement("td");
            durationCell.textContent = job.lastRunDurationMillis !== null
                && job.lastRunDurationMillis !== undefined
                ? String(job.lastRunDurationMillis) + " ms"
                : job.lastRunStatus === "RUNNING" ? "Running..." : "-";
            var jobActionsCell = document.createElement("td");
            var jobActions = document.createElement("div");
            jobActions.className = "row-actions";
            jobActions.appendChild(createAction("Edit job", editSchedule, job.id, false));
            jobActions.appendChild(createAction("Run now", triggerSchedule, job.id, false));
            jobActions.appendChild(createAction("Add trigger", beginAddTrigger, job.id, false));
            jobActions.appendChild(createAction("Delete job", deleteSchedule, job.id, true));
            jobActionsCell.appendChild(jobActions);
            [jobCell, jobScheduleCell, handlerCell, stateCell, nextCell, lastRunCell,
                durationCell, jobActionsCell].forEach(function (cell) { jobRow.appendChild(cell); });
            body.appendChild(jobRow);

            (job.triggers || []).forEach(function (trigger) {
                var triggerRow = document.createElement("tr");
                triggerRow.className = "trigger-row";
                var triggerCell = document.createElement("td");
                var triggerName = document.createElement("span");
                triggerName.className = "trigger-name";
                triggerName.textContent = "Trigger: " + trigger.name;
                triggerCell.appendChild(triggerName);
                var triggerScheduleCell = document.createElement("td");
                triggerScheduleCell.textContent = describeTrigger(trigger);
                var triggerHandlerCell = document.createElement("td");
                triggerHandlerCell.textContent = "-";
                var triggerStateCell = document.createElement("td");
                triggerStateCell.appendChild(createStatePill(trigger.state));
                var triggerNextCell = document.createElement("td");
                triggerNextCell.textContent = formatDate(trigger.nextFireTime);
                var previousFireCell = document.createElement("td");
                previousFireCell.textContent = formatDate(trigger.previousFireTime);
                var triggerDurationCell = document.createElement("td");
                triggerDurationCell.textContent = "-";
                var triggerActionsCell = document.createElement("td");
                var triggerActions = document.createElement("div");
                triggerActions.className = "row-actions";
                triggerActions.appendChild(createAction("Edit", editTrigger,
                    { jobId: job.id, trigger: trigger }, false));
                if (trigger.state === "PAUSED") {
                    triggerActions.appendChild(createAction("Resume", resumeTrigger,
                        { jobId: job.id, triggerId: trigger.id }, false));
                } else if (trigger.state !== "COMPLETE") {
                    triggerActions.appendChild(createAction("Pause", pauseTrigger,
                        { jobId: job.id, triggerId: trigger.id }, false));
                }
                triggerActions.appendChild(createAction("Delete", deleteTrigger,
                    { jobId: job.id, triggerId: trigger.id, name: trigger.name }, true));
                triggerActionsCell.appendChild(triggerActions);
                [triggerCell, triggerScheduleCell, triggerHandlerCell, triggerStateCell,
                    triggerNextCell, previousFireCell, triggerDurationCell, triggerActionsCell]
                    .forEach(function (cell) { triggerRow.appendChild(cell); });
                body.appendChild(triggerRow);
            });
        });
    }

    function aggregateJobState(triggers) {
        if (triggers.length === 0) {
            return "UNSCHEDULED";
        }
        if (triggers.some(function (trigger) { return trigger.state === "NORMAL"; })) {
            return "NORMAL";
        }
        if (triggers.every(function (trigger) { return trigger.state === "PAUSED"; })) {
            return "PAUSED";
        }
        return "COMPLETE";
    }

    function createStatePill(value) {
        var state = document.createElement("span");
        state.className = "state-pill " + (value === "PAUSED"
            ? "paused" : value === "NORMAL" ? "normal" : "complete");
        state.textContent = value;
        return state;
    }

    function describeTrigger(trigger) {
        if (trigger.type === "CRON") {
            return "CRON · " + trigger.cronExpression;
        }
        if (trigger.type === "ONCE") {
            return "ONCE · " + formatDate(trigger.startAt);
        }
        return "Every " + trigger.intervalMillis + " ms"
            + (trigger.repeatForever ? " · repeats forever" : " · " + trigger.repeatCount + " repeats");
    }

    function renderActiveExecutions(executions) {
        var body = document.getElementById("active-execution-rows");
        var count = document.getElementById("active-execution-count");
        var ordered = executions.slice().sort(function (left, right) {
            var startDifference = new Date(left.startedAt).getTime() - new Date(right.startedAt).getTime();
            return startDifference || left.executionId.localeCompare(right.executionId);
        });
        var runNumbers = Object.create(null);
        body.replaceChildren();
        count.textContent = String(ordered.length) + " IN FLIGHT";

        if (ordered.length === 0) {
            var emptyRow = document.createElement("tr");
            var emptyCell = document.createElement("td");
            emptyCell.colSpan = 6;
            emptyCell.className = "empty-state";
            emptyCell.textContent = "No jobs are currently running.";
            emptyRow.appendChild(emptyCell);
            body.appendChild(emptyRow);
            return;
        }

        ordered.forEach(function (execution) {
            var runNumber = (runNumbers[execution.scheduleId] || 0) + 1;
            runNumbers[execution.scheduleId] = runNumber;

            var row = document.createElement("tr");
            var scheduleCell = document.createElement("td");
            var executionName = document.createElement("span");
            executionName.className = "active-execution-name";
            var scheduleName = document.createElement("span");
            scheduleName.className = "schedule-name";
            scheduleName.textContent = execution.scheduleName;
            executionName.appendChild(scheduleName);
            if (execution.status === "RUNNING") {
                var spinner = document.createElement("span");
                spinner.className = "execution-spinner";
                spinner.setAttribute("aria-hidden", "true");
                executionName.appendChild(spinner);
            }
            scheduleCell.appendChild(executionName);

            var runCell = document.createElement("td");
            runCell.textContent = "Run " + runNumber;

            var handlerCell = document.createElement("td");
            handlerCell.textContent = execution.handlerType;

            var statusCell = document.createElement("td");
            var status = document.createElement("span");
            status.className = "execution-status " + execution.status.toLowerCase();
            status.textContent = execution.status;
            statusCell.appendChild(status);

            var startedCell = document.createElement("td");
            startedCell.textContent = formatDate(execution.startedAt);

            var durationCell = document.createElement("td");
            durationCell.textContent = String(execution.elapsedMillis) + " ms";

            row.appendChild(scheduleCell);
            row.appendChild(runCell);
            row.appendChild(handlerCell);
            row.appendChild(statusCell);
            row.appendChild(startedCell);
            row.appendChild(durationCell);
            body.appendChild(row);
        });
    }

    function loadSchedules() {
        return api("/api/v1/jobs").then(function (items) {
            schedules = items;
            renderSchedules();
        });
    }

    function scheduleScheduleRefresh() {
        if (scheduleRefreshTimeout !== null) {
            window.clearTimeout(scheduleRefreshTimeout);
        }
        scheduleRefreshTimeout = window.setTimeout(function () {
            scheduleRefreshTimeout = null;
            loadSchedules().catch(function (error) { showNotice(error.message, true); });
        }, 500);
    }

    function updateScheduleAction(id, action, successMessage) {
        return api("/api/v1/jobs/" + encodeURIComponent(id) + "/" + action, {
            method: "POST"
        }).then(function () {
            showNotice(successMessage, false);
            window.refreshSchedulerStatus();
            return loadSchedules();
        }).catch(function (error) {
            showNotice(error.message, true);
        });
    }

    function pauseSchedule(id) {
        return updateScheduleAction(id, "pause", "Schedule paused.");
    }

    function resumeSchedule(id) {
        return updateScheduleAction(id, "resume", "Schedule resumed.");
    }

    function updateTriggerAction(target, action, successMessage) {
        return api("/api/v1/jobs/" + encodeURIComponent(target.jobId)
            + "/triggers/" + encodeURIComponent(target.triggerId) + "/" + action, {
            method: "POST"
        }).then(function () {
            showNotice(successMessage, false);
            return loadSchedules();
        }).catch(function (error) {
            showNotice(error.message, true);
        });
    }

    function pauseTrigger(target) {
        return updateTriggerAction(target, "pause", "Trigger paused.");
    }

    function resumeTrigger(target) {
        return updateTriggerAction(target, "resume", "Trigger resumed.");
    }

    function deleteTrigger(target) {
        if (!window.confirm("Delete trigger \"" + target.name + "\"? The job will remain.")) {
            return;
        }
        api("/api/v1/jobs/" + encodeURIComponent(target.jobId)
            + "/triggers/" + encodeURIComponent(target.triggerId), { method: "DELETE" })
            .then(function () {
                showNotice("Trigger deleted. The job remains available.", false);
                return loadSchedules();
            }).catch(function (error) {
                showNotice(error.message, true);
            });
    }

    function triggerSchedule(id) {
        return api("/api/v1/jobs/" + encodeURIComponent(id) + "/run-now", {
            method: "POST"
        }).then(function () {
            window.refreshSchedulerStatus();
            scheduleScheduleRefresh();
        }).catch(function (error) {
            showNotice(error.message, true);
        });
    }

    function deleteSchedule(id) {
        var schedule = schedules.find(function (item) { return item.id === id; });
        if (!window.confirm("Delete job \"" + (schedule ? schedule.name : id)
                + "\" and all of its triggers?")) {
            return;
        }
        api("/api/v1/jobs/" + encodeURIComponent(id), { method: "DELETE" })
            .then(function () {
                showNotice("Job and its triggers deleted.", false);
                return loadSchedules();
            }).catch(function (error) {
                showNotice(error.message, true);
            });
    }

    function refreshAll() {
        return loadSchedules().catch(function (error) { showNotice(error.message, true); });
    }

    var previousActiveExecutionIds = [];
    document.addEventListener("scheduler-status-updated", function (event) {
        var executions = event.detail.activeExecutions || [];
        var executionStates = executions.map(function (execution) {
            return execution.executionId + ":" + execution.status;
        }).sort();
        var activeRunsChanged = executionStates.join("|") !== previousActiveExecutionIds.join("|");
        previousActiveExecutionIds = executionStates;
        renderActiveExecutions(executions);
        if (activeRunsChanged) {
            scheduleScheduleRefresh();
        }
    });

    function updateScheduleFields() {
        var type = typeSelect.value;
        document.getElementById("cron-field").hidden = type !== "CRON";
        document.getElementById("interval-field").hidden = type !== "SIMPLE";
        document.getElementById("repeat-field").hidden = type !== "SIMPLE";
        document.getElementById("start-field").hidden = type === "CRON";
        document.getElementById("cron-expression").required = type === "CRON";
        document.getElementById("interval-millis").required = type === "SIMPLE";
        document.getElementById("start-at").required = type === "ONCE";
    }

    function buildTriggerRequest(name) {
        var type = typeSelect.value;
        var request = {
            name: name,
            type: type,
            timeZoneId: document.getElementById("timezone").value.trim() || null,
            misfirePolicy: document.getElementById("misfire-policy").value,
            excludeWeekends: document.getElementById("exclude-weekends").checked,
            excludedDates: document.getElementById("excluded-dates").value.split(/[,\s]+/)
                .map(function (value) { return value.trim(); }).filter(Boolean)
        };
        if (type === "CRON") {
            request.cronExpression = document.getElementById("cron-expression").value.trim();
        }
        if (type === "SIMPLE") {
            request.intervalMillis = Number(document.getElementById("interval-millis").value);
            request.repeatForever = document.getElementById("repeat-forever").checked;
            if (!request.repeatForever) {
                request.repeatCount = Number(document.getElementById("repeat-count").value);
            }
        }
        if (type === "ONCE" || document.getElementById("start-at").value) {
            var startAt = document.getElementById("start-at").value;
            if (startAt) {
                request.startAt = new Date(startAt).toISOString();
            }
        }
        return request;
    }

    function buildJobRequest() {
        return {
            name: scheduleForm.elements.name.value.trim(),
            groupName: scheduleForm.elements.groupName.value.trim(),
            jobType: scheduleForm.elements.jobType.value,
            parameters: JSON.parse(document.getElementById("parameters").value)
        };
    }

    function toLocalDateTime(value) {
        if (!value) {
            return "";
        }
        var date = new Date(value);
        if (isNaN(date.getTime())) {
            return "";
        }
        date.setMinutes(date.getMinutes() - date.getTimezoneOffset());
        return date.toISOString().slice(0, 16);
    }

    function setFormMode(mode) {
        var isTriggerMode = mode === "addTrigger" || mode === "editTrigger";
        ["job-name-field", "job-group-field", "job-handler-field", "job-parameters-field"]
            .forEach(function (id) {
                var field = document.getElementById(id);
                field.hidden = isTriggerMode;
                Array.prototype.forEach.call(field.querySelectorAll("input, select, textarea"),
                    function (input) { input.disabled = isTriggerMode; });
            });
        Array.prototype.forEach.call(document.querySelectorAll("[data-trigger-field]"), function (field) {
            field.hidden = !isTriggerMode;
            Array.prototype.forEach.call(field.querySelectorAll("input, select, textarea"),
                function (input) { input.disabled = !isTriggerMode; });
        });
        document.getElementById("trigger-name").required = isTriggerMode;
        document.getElementById("schedule-form-title").textContent = mode === "addTrigger"
            ? "Add trigger to " + (schedules.find(function (item) {
                return item.id === addingTriggerToJobId;
            }) || {}).name
            : mode === "editTrigger" ? "Edit trigger"
                : mode === "editJob" ? "Edit job" : "Create a job";
        document.getElementById("schedule-form-tag").textContent = mode === "addTrigger"
            ? "NEW TRIGGER" : mode === "editTrigger" ? "EDIT TRIGGER"
                : mode === "editJob" ? "EDIT JOB" : "NEW JOB";
        document.getElementById("create-button-label").textContent = mode === "addTrigger"
            ? "Add trigger" : mode === "editTrigger" || mode === "editJob"
                ? "Save changes" : "Create job";
        document.getElementById("cancel-edit").hidden = mode === "createJob";
    }

    function resetScheduleForm() {
        editingScheduleId = null;
        editingTrigger = null;
        addingTriggerToJobId = null;
        scheduleForm.reset();
        jobTypeSelect.value = "log";
        lastParameterExample = parameterExamples.log;
        document.getElementById("parameters").value = lastParameterExample;
        document.getElementById("trigger-name").required = false;
        document.getElementById("repeat-count").disabled = false;
        typeSelect.value = "CRON";
        updateScheduleFields();
        setFormMode("createJob");
        scheduleError.hidden = true;
    }

    function editSchedule(id) {
        var job = schedules.find(function (item) { return item.id === id; });
        if (!job) {
            showNotice("The selected job is no longer available. Refresh and try again.", true);
            return;
        }
        editingScheduleId = id;
        editingTrigger = null;
        addingTriggerToJobId = null;
        scheduleForm.elements.name.value = job.name;
        scheduleForm.elements.groupName.value = job.groupName;
        jobTypeSelect.value = job.jobType;
        document.getElementById("parameters").value =
            JSON.stringify(job.parameters || {}, null, 2);
        lastParameterExample = null;
        setFormMode("editJob");
        scheduleError.hidden = true;
        scheduleForm.scrollIntoView({ behavior: "smooth", block: "start" });
    }

    function fillTriggerFields(trigger) {
        typeSelect.value = trigger.type || "CRON";
        document.getElementById("cron-expression").value = trigger.cronExpression || "";
        document.getElementById("interval-millis").value = trigger.intervalMillis || "";
        document.getElementById("repeat-forever").checked = Boolean(trigger.repeatForever);
        document.getElementById("repeat-count").value = trigger.repeatCount || 0;
        document.getElementById("repeat-count").disabled = Boolean(trigger.repeatForever);
        document.getElementById("start-at").value = toLocalDateTime(trigger.startAt);
        document.getElementById("timezone").value = trigger.timeZoneId || "";
        document.getElementById("misfire-policy").value = trigger.misfirePolicy || "FIRE_NOW";
        document.getElementById("exclude-weekends").checked = Boolean(trigger.excludeWeekends);
        document.getElementById("excluded-dates").value =
            (trigger.excludedDates || []).join(", ");
        updateScheduleFields();
    }

    function beginAddTrigger(jobId) {
        var job = schedules.find(function (item) { return item.id === jobId; });
        if (!job) {
            showNotice("The selected job is no longer available. Refresh and try again.", true);
            return;
        }
        resetScheduleForm();
        addingTriggerToJobId = jobId;
        document.getElementById("trigger-name").value = "";
        fillTriggerFields({
            type: "CRON",
            misfirePolicy: "FIRE_NOW",
            timeZoneId: ""
        });
        setFormMode("addTrigger");
        scheduleForm.scrollIntoView({ behavior: "smooth", block: "start" });
    }

    function editTrigger(target) {
        editingScheduleId = null;
        addingTriggerToJobId = null;
        editingTrigger = { jobId: target.jobId, triggerId: target.trigger.id };
        document.getElementById("trigger-name").value = target.trigger.name;
        fillTriggerFields(target.trigger);
        setFormMode("editTrigger");
        scheduleError.hidden = true;
        scheduleForm.scrollIntoView({ behavior: "smooth", block: "start" });
    }

    scheduleForm.addEventListener("submit", function (event) {
        event.preventDefault();
        scheduleError.hidden = true;
        var request;
        try {
            request = addingTriggerToJobId || editingTrigger
                ? buildTriggerRequest(document.getElementById("trigger-name").value.trim())
                : buildJobRequest();
        } catch (error) {
            showMessage(scheduleError, "Check the form values: " + error.message, true);
            return;
        }

        var submitButton = document.getElementById("create-button");
        var scheduleId = editingScheduleId;
        var triggerEdit = editingTrigger;
        var triggerJobId = addingTriggerToJobId;
        var endpoint = triggerJobId
            ? "/api/v1/jobs/" + encodeURIComponent(triggerJobId) + "/triggers"
            : triggerEdit
                ? "/api/v1/jobs/" + encodeURIComponent(triggerEdit.jobId)
                    + "/triggers/" + encodeURIComponent(triggerEdit.triggerId)
                : scheduleId ? "/api/v1/jobs/" + encodeURIComponent(scheduleId)
                    : "/api/v1/jobs";
        submitButton.disabled = true;
        api(endpoint, {
            method: triggerJobId ? "POST" : (triggerEdit || scheduleId) ? "PUT" : "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(request)
        }).then(function () {
            resetScheduleForm();
            showMessage(scheduleError, triggerJobId ? "Trigger added."
                : triggerEdit ? "Trigger updated."
                    : scheduleId ? "Job updated." : "Job created.", false);
            return loadSchedules();
        }).catch(function (error) {
            showMessage(scheduleError, error.message, true);
        }).finally(function () {
            submitButton.disabled = false;
        });
    });

    document.getElementById("schedule-search").addEventListener("input", renderSchedules);
    document.getElementById("refresh-button").addEventListener("click", refreshAll);
    document.getElementById("cancel-edit").addEventListener("click", resetScheduleForm);
    typeSelect.addEventListener("change", updateScheduleFields);
    jobTypeSelect.addEventListener("change", function () {
        var parameters = document.getElementById("parameters");
        if (!editingScheduleId && !addingTriggerToJobId
                && parameters.value === lastParameterExample) {
            lastParameterExample = parameterExamples[jobTypeSelect.value] || "{}";
            parameters.value = lastParameterExample;
        }
    });
    document.getElementById("repeat-forever").addEventListener("change", function (event) {
        document.getElementById("repeat-count").disabled = event.target.checked;
    });
    updateScheduleFields();
    setFormMode("createJob");
    refreshAll();
    window.setInterval(function () {
        loadSchedules().catch(function (error) {
            showNotice(error.message, true);
        });
    }, 15000);
}());
