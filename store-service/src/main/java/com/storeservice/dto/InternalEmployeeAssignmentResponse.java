package com.storeservice.dto;

public record InternalEmployeeAssignmentResponse(
        Long userId,
        Long employeeAccountId,
        Long storeId,
        String designation,
        String employmentStatus
) {
}
