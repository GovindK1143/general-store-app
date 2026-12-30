package com.posservice.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record AddPosSaleItemRequest(

        @NotNull
        @Positive
        Long productId,

        @NotNull
        @Positive
        BigDecimal quantity

) {
}