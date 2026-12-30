package com.posservice.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record PosSaleResponse(
        Long id,
        String transactionNumber,
        Long storeId,
        Long employeeAccountId,
        String transactionStatus,
        String paymentStatus,
        String inventoryDeductionStatus,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal taxableAmount,
        BigDecimal taxAmount,
        BigDecimal cgstAmount,
        BigDecimal sgstAmount,
        BigDecimal igstAmount,
        BigDecimal totalAmount,
        LocalDateTime createdAt,
        List<PosSaleItemResponse> items
) {
}