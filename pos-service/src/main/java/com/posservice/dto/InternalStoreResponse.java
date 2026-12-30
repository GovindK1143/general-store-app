package com.posservice.dto;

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
    public String getFullAddress() {

        return String.join(
                ", ",
                java.util.stream.Stream.of(
                                addressLine1,
                                addressLine2,
                                city,
                                state,
                                pincode
                        )
                        .filter(value -> value != null && !value.isBlank())
                        .toList()
        );
    }
}