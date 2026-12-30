package com.posservice.dto;

import java.util.List;

public record PosStockBatchSaleResponse(
        Long storeId,
        Long posTransactionId,
        String status,
        List<InventoryAvailabilityResponse> inventory
) {
}