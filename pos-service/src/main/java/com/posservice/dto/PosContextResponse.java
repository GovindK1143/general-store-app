package com.posservice.dto;

public record PosContextResponse(
        Long userId,
        String role,
        Long storeId,
        String storeCode,
        String storeName,
        String designation,
        String timezone
) {
}
