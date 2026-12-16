package com.orderservice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.stereotype.Service;

/**
 * Calculates GST from GST-inclusive selling prices.
 *
 * Discounts are deducted from the GST-inclusive amount before extracting
 * taxable value and tax. All monetary results are rounded to two decimals.
 */
@Service
public class GstCalculationService {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final int MONEY_SCALE = 2;
    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public LineCalculation calculateInclusive(
            BigDecimal unitPriceInclusive,
            int quantity,
            BigDecimal discountInclusive,
            BigDecimal gstRate,
            boolean intraState) {

        if (unitPriceInclusive == null || unitPriceInclusive.signum() < 0) {
            throw new IllegalArgumentException("GST-inclusive unit price must be zero or greater.");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than zero.");
        }
        if (discountInclusive == null || discountInclusive.signum() < 0) {
            throw new IllegalArgumentException("Inclusive discount cannot be negative.");
        }
        if (gstRate == null || gstRate.signum() < 0
                || gstRate.compareTo(ONE_HUNDRED) > 0) {
            throw new IllegalArgumentException("A valid GST rate between 0 and 100 is required.");
        }

        BigDecimal gross = money(unitPriceInclusive)
                .multiply(BigDecimal.valueOf(quantity))
                .setScale(MONEY_SCALE, ROUNDING);

        BigDecimal discount = money(discountInclusive);
        if (discount.compareTo(gross) > 0) {
            throw new IllegalArgumentException("Discount cannot exceed the line gross amount.");
        }

        BigDecimal netInclusive = gross.subtract(discount)
                .setScale(MONEY_SCALE, ROUNDING);

        BigDecimal taxable;
        if (gstRate.signum() == 0) {
            taxable = netInclusive;
        } else {
            taxable = netInclusive
                    .multiply(ONE_HUNDRED)
                    .divide(ONE_HUNDRED.add(gstRate), MONEY_SCALE, ROUNDING);
        }

        BigDecimal totalTax = netInclusive.subtract(taxable)
                .setScale(MONEY_SCALE, ROUNDING);

        BigDecimal cgst = ZERO;
        BigDecimal sgst = ZERO;
        BigDecimal igst = ZERO;

        if (intraState) {
            cgst = totalTax.divide(new BigDecimal("2"), MONEY_SCALE, ROUNDING);
            // Assign any rounding remainder to SGST so the components always
            // reconcile exactly to the calculated total tax.
            sgst = totalTax.subtract(cgst).setScale(MONEY_SCALE, ROUNDING);
        } else {
            igst = totalTax;
        }

        return new LineCalculation(
                gross,
                discount,
                taxable,
                totalTax,
                cgst,
                sgst,
                igst,
                netInclusive
        );
    }

    private BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, ROUNDING);
    }

    public record LineCalculation(
            BigDecimal grossAmountInclusive,
            BigDecimal discountAmountInclusive,
            BigDecimal taxableAmount,
            BigDecimal taxAmount,
            BigDecimal cgstAmount,
            BigDecimal sgstAmount,
            BigDecimal igstAmount,
            BigDecimal lineTotalInclusive) {
    }
}
