package com.corescheduler.config;

import com.corescheduler.config.runtime.RuntimeSettingsService;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

import javax.servlet.Filter;

@Configuration
public class ApiSecurityConfiguration {

    @Bean
    public RuntimeLoginFilter runtimeLoginFilter(RuntimeSettingsService runtimeSettingsService) {
        return new RuntimeLoginFilter(runtimeSettingsService);
    }

    @Bean
    public UserDetailsService schedulerUserDetailsService() {
        return new InMemoryUserDetailsManager();
    }

    @Bean
    public FilterRegistrationBean<Filter> disableContainerFilterRegistration(RuntimeLoginFilter filter) {
        FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<Filter>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain schedulerSecurityFilterChain(
            HttpSecurity http,
            RuntimeLoginFilter runtimeLoginFilter,
            RuntimeSettingsService runtimeSettingsService) throws Exception {
        http.csrf()
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .ignoringRequestMatchers(request -> {
                    String apiPath = request.getContextPath() + "/api/v1/";
                    return !runtimeSettingsService.isLoginRequired()
                            && request.getRequestURI().startsWith(apiPath);
                })
                .and()
                .authorizeRequests()
                .antMatchers(
                        "/", "/login", "/assets/**",
                        "/api/v1/auth/login", "/api/v1/auth/status", "/api/v1/auth/logout",
                        "/actuator/health", "/actuator/health/**", "/error")
                .permitAll()
                .anyRequest().permitAll()
                .and()
                .addFilterBefore(runtimeLoginFilter, AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
