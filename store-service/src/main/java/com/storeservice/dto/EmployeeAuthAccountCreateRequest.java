package com.storeservice.dto;

public record EmployeeAuthAccountCreateRequest(
        String name,
        String email,
        String password,
        String role
) {
}