package com.cartservice.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateOrderRequest {

    private Long storeId;

    private Long addressId;

    private List<OrderItemRequest> items;

    @jakarta.validation.constraints.Pattern(regexp = "UPI|CARD|NET_BANKING|WALLET")
    private String paymentMethod;
}
