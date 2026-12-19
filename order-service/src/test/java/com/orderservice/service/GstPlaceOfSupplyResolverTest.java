
package com.orderservice.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GstPlaceOfSupplyResolverTest {

    private final GstPlaceOfSupplyResolver resolver =
            new GstPlaceOfSupplyResolver();

    private static final String VALID_AP_GSTIN =
            "37ABCDE1234F1Z5";

    @Test
    void shouldIdentifyIntraStateSale() {

        boolean result = resolver.isIntraState(
                "Andhra Pradesh",
                VALID_AP_GSTIN,
                "Andhra Pradesh"
        );

        assertTrue(result);
    }

    @Test
    void shouldIdentifyInterStateSale() {

        boolean result = resolver.isIntraState(
                "Andhra Pradesh",
                VALID_AP_GSTIN,
                "Telangana"
        );

        assertFalse(result);
    }

    @Test
    void shouldUseSellerStateWhenGstinIsMissing() {

        boolean result = resolver.isIntraState(
                "Andhra Pradesh",
                null,
                "Andhra Pradesh"
        );

        assertTrue(result);
    }

    @Test
    void shouldSupportStateAbbreviations() {

        assertTrue(
                resolver.isIntraState(
                        "AP",
                        VALID_AP_GSTIN,
                        "Andhra Pradesh"
                )
        );

        assertFalse(
                resolver.isIntraState(
                        "AP",
                        VALID_AP_GSTIN,
                        "TS"
                )
        );
    }

    @Test
    void shouldRejectInvalidGstin() {

        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.isIntraState(
                        "Andhra Pradesh",
                        "INVALID-GSTIN",
                        "Andhra Pradesh"
                )
        );
    }

    @Test
    void shouldRejectGstinWithDifferentStateCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.isIntraState(
                        "Andhra Pradesh",
                        "36ABCDE1234F1Z5",
                        "Andhra Pradesh"
                )
        );
    }

    @Test
    void shouldRejectMissingSellerState() {

        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.isIntraState(
                        null,
                        VALID_AP_GSTIN,
                        "Andhra Pradesh"
                )
        );
    }

    @Test
    void shouldRejectMissingDeliveryState() {

        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.isIntraState(
                        "Andhra Pradesh",
                        VALID_AP_GSTIN,
                        null
                )
        );
    }

    @Test
    void shouldSupportOdishaLegacyName() {

        assertTrue(
                resolver.isIntraState(
                        "Orissa",
                        null,
                        "Odisha"
                )
        );
    }
}
