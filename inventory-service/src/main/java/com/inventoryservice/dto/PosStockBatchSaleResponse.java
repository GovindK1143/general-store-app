package com.inventoryservice.dto;

import java.util.List;

public record PosStockBatchSaleResponse(

        Long storeId,

        Long posTransactionId,

        String status,

        List<InventoryResponse> inventory

) {
}