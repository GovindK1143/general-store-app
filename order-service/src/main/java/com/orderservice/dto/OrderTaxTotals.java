package com.orderservice.dto;

import java.math.BigDecimal;
import java.util.List;
import java.math.RoundingMode;

import com.orderservice.model.OrderItem;

/** Read-only aggregate of the tax snapshots stored on order items. */
public record OrderTaxTotals(
        BigDecimal taxableAmount,
        BigDecimal taxAmount,
        BigDecimal cgstAmount,
        BigDecimal sgstAmount,
        BigDecimal igstAmount) {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    public static OrderTaxTotals fromItems(List<OrderItem> items) {
        BigDecimal taxable = ZERO;
        BigDecimal tax = ZERO;
        BigDecimal cgst = ZERO;
        BigDecimal sgst = ZERO;
        BigDecimal igst = ZERO;
        boolean hasTaxSnapshot = false;

        if (items != null) {
            for (OrderItem item : items) {
                hasTaxSnapshot = hasTaxSnapshot
                        || item.getTaxableAmount() != null
                        || item.getTaxAmount() != null
                        || item.getCgstAmount() != null
                        || item.getSgstAmount() != null
                        || item.getIgstAmount() != null;

                taxable = taxable.add(value(item.getTaxableAmount()));
                tax = tax.add(value(item.getTaxAmount()));
                cgst = cgst.add(value(item.getCgstAmount()));
                sgst = sgst.add(value(item.getSgstAmount()));
                igst = igst.add(value(item.getIgstAmount()));
            }
        }

        if (!hasTaxSnapshot) {
            return new OrderTaxTotals(null, null, null, null, null);
        }

        return new OrderTaxTotals(
                taxable.setScale(2, RoundingMode.HALF_UP),
                tax.setScale(2, RoundingMode.HALF_UP),
                cgst.setScale(2, RoundingMode.HALF_UP),
                sgst.setScale(2, RoundingMode.HALF_UP),
                igst.setScale(2, RoundingMode.HALF_UP)
        );
    }

    private static BigDecimal value(BigDecimal amount) {
        return amount == null ? ZERO : amount;
    }
}
