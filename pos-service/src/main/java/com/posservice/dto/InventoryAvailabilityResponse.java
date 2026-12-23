package com.posservice.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InventoryAvailabilityResponse(
        Long storeId,
        Long productId,
        BigDecimal availableQuantity,
        boolean inStock,
        boolean lowStock
) {
}