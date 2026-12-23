package com.employeeauth.config;

import com.employeeauth.security.EmployeeJwtAuthenticationFilter;
import com.employeeauth.security.InternalStoreServiceKeyFilter;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.http.HttpStatus;

import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final EmployeeJwtAuthenticationFilter jwtFilter;

    private final InternalStoreServiceKeyFilter internalStoreServiceKeyFilter;

    public SecurityConfig(
            EmployeeJwtAuthenticationFilter jwtFilter,
            InternalStoreServiceKeyFilter internalStoreServiceKeyFilter) {

        this.jwtFilter = jwtFilter;
        this.internalStoreServiceKeyFilter =
                internalStoreServiceKeyFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http) throws Exception {

        return http
                .csrf(csrf -> csrf.disable())

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .exceptionHandling(exception ->
                        exception.authenticationEntryPoint(
                                new HttpStatusEntryPoint(
                                        HttpStatus.UNAUTHORIZED
                                )
                        )
                )

                .authorizeHttpRequests(auth -> auth

                        .requestMatchers(
                                "/internal/employee-accounts/**"
                        ).hasRole("STORE_SERVICE")

                        .requestMatchers(
                                "/employee-auth/login",
                                "/employee-auth/refresh",
                                "/employee-auth/logout",
                                "/actuator/health",
                                "/swagger-ui/**",
                                "/v3/api-docs/**"
                        ).permitAll()

                        .anyRequest().authenticated()
                )

                .addFilterBefore(
                        internalStoreServiceKeyFilter,
                        UsernamePasswordAuthenticationFilter.class
                )

                .addFilterBefore(
                        jwtFilter,
                        UsernamePasswordAuthenticationFilter.class
                )

                .build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public FilterRegistrationBean<InternalStoreServiceKeyFilter>
    internalKeyFilterRegistration(
            InternalStoreServiceKeyFilter filter) {

        FilterRegistrationBean<InternalStoreServiceKeyFilter> registration =
                new FilterRegistrationBean<>(filter);

        registration.setEnabled(false);

        return registration;
    }

    @Bean
    public FilterRegistrationBean<EmployeeJwtAuthenticationFilter>
    jwtFilterRegistration(
            EmployeeJwtAuthenticationFilter filter) {

        FilterRegistrationBean<EmployeeJwtAuthenticationFilter> registration =
                new FilterRegistrationBean<>(filter);

        registration.setEnabled(false);

        return registration;
    }
}