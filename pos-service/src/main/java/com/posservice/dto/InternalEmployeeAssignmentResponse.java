package com.posservice.dto;

public record InternalEmployeeAssignmentResponse(
        Long userId,
        Long storeId,
        String designation,
        String employmentStatus
) {
}
