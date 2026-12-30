package com.posservice.dto;

import java.math.BigDecimal;

public record PosInvoiceItemResponse(
        Long productId,
        String productName,
        String sku,
        String hsnCode,
        BigDecimal quantity,
        BigDecimal unitPriceInclusive,
        BigDecimal taxableAmount,
        BigDecimal gstRate,
        BigDecimal cgstAmount,
        BigDecimal sgstAmount,
        BigDecimal igstAmount,
        BigDecimal lineTotal
) {
}