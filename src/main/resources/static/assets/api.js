(function () {
    "use strict";

    function csrfToken() {
        var match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
        return match ? decodeURIComponent(match[1]) : "";
    }

    window.schedulerApi = function (path, options) {
        options = options || {};
        options.credentials = "same-origin";
        options.headers = options.headers || {};
        if (options.method && options.method !== "GET") {
            options.headers["X-XSRF-TOKEN"] = csrfToken();
        }
        return fetch(path, options).then(function (response) {
            if (response.status === 401) {
                window.location.assign("/login");
                throw new Error("A login session is required.");
            }
            if (response.status === 204) {
                return null;
            }
            return response.json().catch(function () {
                return {};
            }).then(function (body) {
                if (!response.ok) {
                    throw new Error(body.error || "The request failed.");
                }
                return body;
            });
        });
    };
}());
