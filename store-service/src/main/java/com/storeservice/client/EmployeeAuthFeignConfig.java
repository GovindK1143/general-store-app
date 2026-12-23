package com.storeservice.client;

import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;

public class EmployeeAuthFeignConfig {

    @Bean
    public RequestInterceptor employeeAuthServiceKeyInterceptor(
            @Value("${quickmart.security.internal.employee-auth-service-key}")
            String serviceKey) {

        if (serviceKey == null || serviceKey.isBlank()) {
            throw new IllegalStateException(
                    "Employee Auth internal service key is not configured"
            );
        }

        return template -> template.header(
                "X-QuickMart-Service-Key",
                serviceKey
        );
    }
}