
package com.inventoryservice.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.inventoryservice.model.enums.BusinessReferenceType;
import com.inventoryservice.model.enums.ReservationStatus;

public record InventoryReservationResponse(

        Long id,

        BusinessReferenceType businessReferenceType,

        Long businessReferenceId,

        Long storeId,

        ReservationStatus status,

        String idempotencyKey,

        LocalDateTime expiresAt,

        LocalDateTime committedAt,

        LocalDateTime releasedAt,

        LocalDateTime createdAt,

        LocalDateTime updatedAt,

        List<Item> items

) {

    public record Item(
            Long productId,
            BigDecimal quantity
    ) {
    }
}
