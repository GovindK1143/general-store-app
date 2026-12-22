package com.employeeauth.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class EmployeeLoginResponse {

    private String accessToken;

    private String refreshToken;

    private String tokenType;

    private long expiresIn;

    private EmployeeDetails employee;

    @Getter
    @AllArgsConstructor
    public static class EmployeeDetails {

        private Long employeeAccountId;

        private String name;

        private String email;

        private String role;
    }
}
