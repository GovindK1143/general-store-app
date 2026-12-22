package com.employeeauth.dto;

import jakarta.validation.constraints.NotBlank;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class EmployeeRefreshRequest {

    @NotBlank(message = "Refresh token is required")
    private String refreshToken;
}
