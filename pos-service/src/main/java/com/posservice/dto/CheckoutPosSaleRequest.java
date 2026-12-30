package com.posservice.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CheckoutPosSaleRequest(

        @NotBlank
        @Pattern(regexp = "CASH|UPI|CARD")
        String paymentMethod,

        @DecimalMin(value = "0.00")
        BigDecimal cashReceived,

        @Size(max = 120)
        String paymentReference

) {
}