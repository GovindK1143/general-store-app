package com.posservice.dto;

public record PosContextResponse(
        Long employeeAccountId,
        String role,
        Long storeId,
        String storeCode,
        String storeName,
        String designation,
        String timezone
) {
}