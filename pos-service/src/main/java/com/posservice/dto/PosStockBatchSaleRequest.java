package com.posservice.dto;

import java.util.List;

public record PosStockBatchSaleRequest(
        Long employeeAccountId,
        List<PosStockSaleItemRequest> items
) {
}