package com.corescheduler.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfiguration {

    @Bean
    public OpenAPI coreSchedulerOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Core Scheduler API")
                        .description("API for managing schedules and monitoring Quartz execution.")
                        .version("v1"));
    }
}
