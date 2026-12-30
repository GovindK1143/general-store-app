package com.posservice.dto;

import jakarta.validation.constraints.Positive;

public record CreatePosSaleRequest(
        @Positive Long storeId
) {
}