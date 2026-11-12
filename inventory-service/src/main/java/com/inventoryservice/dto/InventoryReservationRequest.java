
package com.inventoryservice.dto;

import java.util.List;

import com.inventoryservice.model.enums.BusinessReferenceType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record InventoryReservationRequest(

        @NotNull(message = "Business reference type is required")
        BusinessReferenceType businessReferenceType,

        @NotNull(message = "Business reference ID is required")
        @Positive(message = "Business reference ID must be positive")
        Long businessReferenceId,

        @NotNull(message = "Store ID is required")
        @Positive(message = "Store ID must be positive")
        Long storeId,

        @NotBlank(message = "Idempotency key is required")
        @Size(max = 120, message = "Idempotency key cannot exceed 120 characters")
        String idempotencyKey,

        @NotEmpty(message = "At least one reservation item is required")
        @Valid
        List<InventoryReservationItemRequest> items

) {
}
