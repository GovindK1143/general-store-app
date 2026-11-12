package com.orderservice.dto;

import java.math.BigDecimal;

public record InventoryReservationItemRequest(
        Long productId,
        BigDecimal quantity
) {
}
