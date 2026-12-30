package com.posservice.dto;

import java.math.BigDecimal;

public record PosSaleItemResponse(
        Long id,
        Long productId,
        String sku,
        String barcode,
        String productName,
        String unit,
        String hsnCode,
        BigDecimal quantity,
        BigDecimal unitPriceInclusive,
        BigDecimal grossAmountInclusive,
        BigDecimal discountAmount,
        BigDecimal netAmountInclusive,
        BigDecimal gstRate,
        BigDecimal taxableAmount,
        BigDecimal taxAmount,
        BigDecimal cgstAmount,
        BigDecimal sgstAmount,
        BigDecimal igstAmount,
        BigDecimal lineTotal
) {
}