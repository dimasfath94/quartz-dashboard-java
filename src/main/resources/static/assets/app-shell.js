(function () {
    "use strict";

    var api = window.schedulerApi;
    var logoutButton = document.getElementById("logout-button");

    function refreshSchedulerStatus() {
        return api("/api/v1/status").then(function (status) {
            var dot = document.getElementById("scheduler-status-dot");
            var label = document.getElementById("scheduler-status-label");
            var checked = document.getElementById("status-updated");
            var state = status.status.toLowerCase();
            dot.className = "status-dot " + state;
            label.className = "online-label " + state;
            label.textContent = status.status;
            checked.textContent = "Live status | " + status.status + " | "
                + new Intl.DateTimeFormat("en", {
                    hour: "2-digit",
                    minute: "2-digit",
                    second: "2-digit"
                }).format(new Date(status.checkedAt));
            checked.title = "";
            var executingCount = document.getElementById("executing-count");
            if (executingCount) {
                executingCount.textContent = String(status.currentlyExecutingJobs);
            }
            document.dispatchEvent(new CustomEvent("scheduler-status-updated", {
                detail: status
            }));
        }).catch(function (error) {
            document.getElementById("scheduler-status-dot").className = "status-dot offline";
            document.getElementById("scheduler-status-label").className = "online-label offline";
            document.getElementById("scheduler-status-label").textContent = "UNAVAILABLE";
            var checked = document.getElementById("status-updated");
            checked.textContent = "Live status | Unavailable";
            checked.title = error.message || "The scheduler status request failed.";
            var executingCount = document.getElementById("executing-count");
            if (executingCount) {
                executingCount.textContent = "-";
            }
        });
    }

    window.refreshSchedulerStatus = refreshSchedulerStatus;

    function refreshAuthStatus() {
        return api("/api/v1/auth/status").then(function (status) {
            document.getElementById("auth-mode").textContent =
                status.loginRequired ? "LOGIN REQUIRED" : "LOGIN DISABLED";
            logoutButton.hidden = !status.authenticated;
        });
    }

    logoutButton.addEventListener("click", function () {
        api("/api/v1/auth/logout", { method: "POST" }).then(function () {
            window.location.assign("/login");
        }).catch(function (error) {
            var notice = document.getElementById("notice");
            if (notice) {
                notice.textContent = error.message;
                notice.className = "notice";
                notice.hidden = false;
            } else {
                window.alert(error.message);
            }
        });
    });

    refreshSchedulerStatus();
    refreshAuthStatus();
    window.setInterval(refreshSchedulerStatus, 5000);
}());
