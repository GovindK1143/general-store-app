
package com.orderservice.dto;

import java.math.BigDecimal;

public record OnlineStoreResponse(

        Long id,

        String storeCode,

        String storeName,

        String addressLine1,

        String addressLine2,

        String city,

        String state,

        String pincode,

        BigDecimal latitude,

        BigDecimal longitude,

        BigDecimal maxDeliveryRadiusKm,

        Boolean onlineFulfillmentEnabled,

        String status,

        String timezone,

        String gstin

) {
}
