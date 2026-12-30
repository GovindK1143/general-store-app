package com.posservice.dto;

import java.math.BigDecimal;

public record PosStockSaleItemRequest(
        Long productId,
        BigDecimal quantity
) {
}