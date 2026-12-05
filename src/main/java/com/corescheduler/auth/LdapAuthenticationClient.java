package com.corescheduler.auth;

public interface LdapAuthenticationClient {

    String authenticate(String username, String password);
}
