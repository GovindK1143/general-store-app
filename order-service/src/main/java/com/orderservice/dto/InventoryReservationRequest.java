
package com.orderservice.dto;

import java.util.List;

public record InventoryReservationRequest(
        String businessReferenceType,
        Long businessReferenceId,
        Long storeId,
        String idempotencyKey,
        List<InventoryReservationItemRequest> items
) {
}
