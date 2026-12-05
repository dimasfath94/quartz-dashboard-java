(function () {
    "use strict";

    var key = "core-scheduler-theme";
    var storedTheme = window.localStorage.getItem(key);
    var prefersDark = window.matchMedia
        && window.matchMedia("(prefers-color-scheme: dark)").matches;
    var theme = storedTheme || (prefersDark ? "dark" : "light");
    var button = document.getElementById("theme-toggle");

    function applyTheme(value) {
        theme = value;
        document.documentElement.setAttribute("data-theme", theme);
        button.setAttribute("aria-pressed", String(theme === "dark"));
        button.setAttribute("aria-label", theme === "dark"
            ? "Switch to light mode" : "Switch to dark mode");
        button.querySelector("span").textContent = theme === "dark" ? "Light mode" : "Dark mode";
        document.querySelector('meta[name="theme-color"]').setAttribute(
            "content", theme === "dark" ? "#101523" : "#f5f7fb");
    }

    applyTheme(theme);
    button.addEventListener("click", function () {
        var nextTheme = theme === "dark" ? "light" : "dark";
        window.localStorage.setItem(key, nextTheme);
        applyTheme(nextTheme);
    });
}());
