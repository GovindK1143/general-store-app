package com.cartservice.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CheckoutRequest {

    @NotNull(message = "Store ID is required")
    @Positive(message = "Store ID must be greater than zero")
    private Long storeId;

    @NotNull(message = "Delivery address ID is required")
    @Positive(message = "Delivery address ID must be greater than zero")
    private Long addressId;

    @jakarta.validation.constraints.Pattern(regexp = "UPI|CARD|NET_BANKING|WALLET")
    private String paymentMethod;
}
