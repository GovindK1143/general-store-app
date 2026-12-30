package com.posservice.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record PosInvoiceResponse(
        Long id,
        String invoiceNumber,
        Long saleId,
        Long storeId,
        String sellerName,
        String sellerAddress,
        String sellerGstin,
        BigDecimal taxableAmount,
        BigDecimal cgstAmount,
        BigDecimal sgstAmount,
        BigDecimal igstAmount,
        BigDecimal totalTax,
        BigDecimal grandTotal,
        LocalDateTime issuedAt,
        List<PosInvoiceItemResponse> items
) {
}