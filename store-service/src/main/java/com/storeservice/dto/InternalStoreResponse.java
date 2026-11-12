
package com.storeservice.dto;

public record InternalStoreResponse(
        Long id,
        String storeCode,
        String storeName,
        Boolean onlineFulfillmentEnabled,
        String status,
        String timezone
) {
}
