package com.storeservice.dto;

public record InternalEmployeeAssignmentResponse(
        Long userId,
        Long storeId,
        String designation,
        String employmentStatus
) {
}