package com.storeservice.dto;

public record EmployeeAuthAccountResponse(
        Long employeeAccountId,
        String name,
        String email,
        String role,
        String accountStatus
) {
}