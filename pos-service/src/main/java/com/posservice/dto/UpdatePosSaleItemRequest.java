package com.posservice.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record UpdatePosSaleItemRequest(

        @NotNull
        @Positive
        BigDecimal quantity

) {
}