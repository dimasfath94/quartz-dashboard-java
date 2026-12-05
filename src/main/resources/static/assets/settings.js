(function () {
    "use strict";

    var api = window.schedulerApi;
    var settingsForm = document.getElementById("settings-form");
    var settingsMessage = document.getElementById("settings-message");

    function showMessage(message, isError) {
        settingsMessage.textContent = message;
        settingsMessage.className = isError ? "form-message" : "form-message success";
        settingsMessage.hidden = false;
    }

    function loadSettings() {
        return api("/api/v1/settings").then(function (settings) {
            document.getElementById("is-login").checked = settings.loginRequired;
            document.getElementById("login-api-url").value = settings.loginApiUrl || "";
            document.getElementById("ui-title").value = settings.uiTitle;
            document.getElementById("default-time-zone").value = settings.defaultTimeZone;
            document.getElementById("default-misfire").value = settings.defaultMisfirePolicy;
            document.getElementById("quartz-thread-count").value = settings.quartzThreadCount;
            document.getElementById("quartz-thread-priority").value = settings.quartzThreadPriority;
            document.getElementById("quartz-clustered").checked = settings.quartzClustered;
            document.getElementById("quartz-checkin").value = settings.quartzClusterCheckinInterval;
            document.getElementById("quartz-misfire-threshold").value = settings.quartzMisfireThreshold;
            document.title = settings.uiTitle + " | Settings";
            document.querySelectorAll(".brand strong").forEach(function (item) {
                item.textContent = settings.uiTitle;
            });
        });
    }

    settingsForm.addEventListener("submit", function (event) {
        event.preventDefault();
        settingsMessage.hidden = true;
        var settings = {
            loginRequired: document.getElementById("is-login").checked,
            loginApiUrl: document.getElementById("login-api-url").value.trim(),
            uiTitle: document.getElementById("ui-title").value.trim(),
            defaultTimeZone: document.getElementById("default-time-zone").value.trim(),
            defaultMisfirePolicy: document.getElementById("default-misfire").value,
            quartzThreadCount: Number(document.getElementById("quartz-thread-count").value),
            quartzThreadPriority: Number(document.getElementById("quartz-thread-priority").value),
            quartzClustered: document.getElementById("quartz-clustered").checked,
            quartzClusterCheckinInterval: Number(document.getElementById("quartz-checkin").value),
            quartzMisfireThreshold: Number(document.getElementById("quartz-misfire-threshold").value)
        };
        var saveButton = document.getElementById("save-settings");
        saveButton.disabled = true;
        api("/api/v1/settings", {
            method: "PUT",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(settings)
        }).then(function (saved) {
            showMessage(
                "Settings saved. Quartz engine changes take effect after the application restarts.",
                false);
            document.getElementById("auth-mode").textContent =
                saved.loginRequired ? "LOGIN REQUIRED" : "LOGIN DISABLED";
            document.title = saved.uiTitle + " | Settings";
            if (saved.loginRequired) {
                window.setTimeout(function () { window.location.assign("/login"); }, 700);
            }
        }).catch(function (error) {
            showMessage(error.message, true);
        }).finally(function () {
            saveButton.disabled = false;
        });
    });

    document.getElementById("is-login").addEventListener("change", function (event) {
        if (event.target.checked) {
            showMessage(
                "Save the login API URL first. Enabling login requires directory authentication.",
                false);
        } else {
            settingsMessage.hidden = true;
        }
    });

    loadSettings().catch(function (error) {
        showMessage(error.message, true);
    });
}());
