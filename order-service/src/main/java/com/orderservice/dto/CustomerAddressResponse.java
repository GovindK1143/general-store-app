
package com.orderservice.dto;

import java.math.BigDecimal;

public record CustomerAddressResponse(

        Long id,

        String label,

        String recipientName,

        String mobile,

        String houseFlat,

        String streetArea,

        String city,

        String state,

        String pincode,

        String landmark,

        boolean defaultAddress,

        // Customer delivery coordinates from User Service.
        BigDecimal latitude,

        BigDecimal longitude

) {
}
