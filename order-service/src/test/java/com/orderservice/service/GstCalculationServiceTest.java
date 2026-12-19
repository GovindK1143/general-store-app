
package com.orderservice.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class GstCalculationServiceTest {

    private final GstCalculationService service =
            new GstCalculationService();

    @Test
    void shouldCalculateInclusiveGstForIntraStateSale() {

        GstCalculationService.LineCalculation result =
                service.calculateInclusive(
                        new BigDecimal("110.00"),
                        1,
                        new BigDecimal("0.00"),
                        new BigDecimal("5.00"),
                        true
                );

        assertEquals(new BigDecimal("110.00"), result.grossAmountInclusive());
        assertEquals(new BigDecimal("0.00"), result.discountAmountInclusive());
        assertEquals(new BigDecimal("104.76"), result.taxableAmount());
        assertEquals(new BigDecimal("5.24"), result.taxAmount());
        assertEquals(new BigDecimal("2.62"), result.cgstAmount());
        assertEquals(new BigDecimal("2.62"), result.sgstAmount());
        assertEquals(new BigDecimal("0.00"), result.igstAmount());
        assertEquals(new BigDecimal("110.00"), result.lineTotalInclusive());
    }

    @Test
    void shouldCalculateInclusiveGstForInterStateSale() {

        GstCalculationService.LineCalculation result =
                service.calculateInclusive(
                        new BigDecimal("110.00"),
                        1,
                        BigDecimal.ZERO,
                        new BigDecimal("5.00"),
                        false
                );

        assertEquals(new BigDecimal("104.76"), result.taxableAmount());
        assertEquals(new BigDecimal("5.24"), result.taxAmount());
        assertEquals(new BigDecimal("0.00"), result.cgstAmount());
        assertEquals(new BigDecimal("0.00"), result.sgstAmount());
        assertEquals(new BigDecimal("5.24"), result.igstAmount());
    }

    @Test
    void shouldApplyDiscountBeforeCalculatingGst() {

        GstCalculationService.LineCalculation result =
                service.calculateInclusive(
                        new BigDecimal("110.00"),
                        1,
                        new BigDecimal("10.00"),
                        new BigDecimal("5.00"),
                        true
                );

        assertEquals(new BigDecimal("110.00"), result.grossAmountInclusive());
        assertEquals(new BigDecimal("10.00"), result.discountAmountInclusive());
        assertEquals(new BigDecimal("95.24"), result.taxableAmount());
        assertEquals(new BigDecimal("4.76"), result.taxAmount());
        assertEquals(new BigDecimal("100.00"), result.lineTotalInclusive());
    }

    @Test
    void shouldCalculateMultipleQuantity() {

        GstCalculationService.LineCalculation result =
                service.calculateInclusive(
                        new BigDecimal("110.00"),
                        2,
                        BigDecimal.ZERO,
                        new BigDecimal("5.00"),
                        true
                );

        assertEquals(new BigDecimal("220.00"), result.grossAmountInclusive());
        assertEquals(new BigDecimal("209.52"), result.taxableAmount());
        assertEquals(new BigDecimal("10.48"), result.taxAmount());
        assertEquals(new BigDecimal("220.00"), result.lineTotalInclusive());
    }

    @Test
    void shouldCalculateZeroRateGst() {

        GstCalculationService.LineCalculation result =
                service.calculateInclusive(
                        new BigDecimal("100.00"),
                        1,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        true
                );

        assertEquals(new BigDecimal("100.00"), result.taxableAmount());
        assertEquals(new BigDecimal("0.00"), result.taxAmount());
        assertEquals(new BigDecimal("0.00"), result.cgstAmount());
        assertEquals(new BigDecimal("0.00"), result.sgstAmount());
        assertEquals(new BigDecimal("0.00"), result.igstAmount());
    }

    @Test
    void shouldRoundUsingHalfUp() {

        GstCalculationService.LineCalculation result =
                service.calculateInclusive(
                        new BigDecimal("10.05"),
                        1,
                        BigDecimal.ZERO,
                        new BigDecimal("5.00"),
                        true
                );

        assertEquals(new BigDecimal("9.57"), result.taxableAmount());
        assertEquals(new BigDecimal("0.48"), result.taxAmount());

        assertEquals(
                result.taxAmount(),
                result.cgstAmount().add(result.sgstAmount())
        );
    }

    @Test
    void shouldRejectNegativeSellingPrice() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.calculateInclusive(
                        new BigDecimal("-10.00"),
                        1,
                        BigDecimal.ZERO,
                        new BigDecimal("5.00"),
                        true
                )
        );
    }

    @Test
    void shouldRejectZeroQuantity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.calculateInclusive(
                        new BigDecimal("100.00"),
                        0,
                        BigDecimal.ZERO,
                        new BigDecimal("5.00"),
                        true
                )
        );
    }

    @Test
    void shouldRejectDiscountGreaterThanGrossAmount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.calculateInclusive(
                        new BigDecimal("100.00"),
                        1,
                        new BigDecimal("110.00"),
                        new BigDecimal("5.00"),
                        true
                )
        );
    }

    @Test
    void shouldRejectGstRateAboveOneHundred() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.calculateInclusive(
                        new BigDecimal("100.00"),
                        1,
                        BigDecimal.ZERO,
                        new BigDecimal("101.00"),
                        true
                )
        );
    }
}
