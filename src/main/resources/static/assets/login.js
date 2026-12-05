(function () {
    "use strict";

    var form = document.getElementById("login-form");
    var errorMessage = document.getElementById("login-error");
    var submitButton = document.getElementById("login-button");

    function csrfToken() {
        var match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
        return match ? decodeURIComponent(match[1]) : "";
    }

    form.addEventListener("submit", function (event) {
        event.preventDefault();
        errorMessage.hidden = true;
        submitButton.disabled = true;

        fetch("/api/v1/auth/login", {
            method: "POST",
            credentials: "same-origin",
            headers: {
                "Content-Type": "application/json",
                "X-XSRF-TOKEN": csrfToken()
            },
            body: JSON.stringify({
                username: form.elements.username.value,
                password: form.elements.password.value
            })
        }).then(function (response) {
            return response.json().then(function (body) {
                if (!response.ok) {
                    throw new Error(body.error || "Sign-in failed. Check your username and password.");
                }
                return body;
            });
        }).then(function () {
            form.elements.password.value = "";
            window.location.assign("/");
        }).catch(function (error) {
            errorMessage.textContent = error.message || "Sign-in failed. Please try again.";
            errorMessage.hidden = false;
        }).finally(function () {
            submitButton.disabled = false;
        });
    });
}());
