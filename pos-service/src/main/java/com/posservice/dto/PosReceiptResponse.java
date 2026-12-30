package com.posservice.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record PosReceiptResponse(
        String receiptTitle,
        String invoiceNumber,
        String transactionNumber,
        String storeName,
        String storeAddress,
        String storeGstin,
        LocalDateTime issuedAt,
        String cashier,
        String paymentMethod,
        String paymentReference,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal taxableAmount,
        BigDecimal cgstAmount,
        BigDecimal sgstAmount,
        BigDecimal igstAmount,
        BigDecimal totalTax,
        BigDecimal grandTotal,
        BigDecimal cashReceived,
        BigDecimal changeReturned,
        List<PosInvoiceItemResponse> items
) {
}