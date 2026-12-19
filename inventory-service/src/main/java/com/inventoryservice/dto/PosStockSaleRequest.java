package com.inventoryservice.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record PosStockSaleRequest(
        @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
        @NotNull @Positive Long posTransactionId,
        @NotNull @Positive Long actorUserId,
        @NotNull @Size(min = 8, max = 120) String idempotencyKey
) {
}