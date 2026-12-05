package com.corescheduler.api;

public class AuthStatusResponse {

    private final boolean loginRequired;
    private final boolean authenticated;

    public AuthStatusResponse(boolean loginRequired, boolean authenticated) {
        this.loginRequired = loginRequired;
        this.authenticated = authenticated;
    }

    public boolean isLoginRequired() {
        return loginRequired;
    }

    public boolean isAuthenticated() {
        return authenticated;
    }
}
