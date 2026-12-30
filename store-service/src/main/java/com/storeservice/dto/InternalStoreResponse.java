package com.storeservice.dto;

public record InternalStoreResponse(
        Long id,
        String storeCode,
        String storeName,
        String addressLine1,
        String addressLine2,
        String city,
        String state,
        String pincode,
        String gstin,
        Boolean onlineFulfillmentEnabled,
        String status,
        String timezone
) {
}