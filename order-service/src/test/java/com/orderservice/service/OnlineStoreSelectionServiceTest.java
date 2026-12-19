
package com.orderservice.service;

import com.orderservice.client.StoreServiceClient;
import com.orderservice.dto.OnlineStoreResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OnlineStoreSelectionServiceTest {

    @Mock
    private StoreServiceClient storeServiceClient;

    @InjectMocks
    private OnlineStoreSelectionService service;

    private OnlineStoreResponse store(
            Long id,
            String status,
            Boolean onlineEnabled,
            String latitude,
            String longitude,
            String radius) {
        return new OnlineStoreResponse(
                id,
                "QM-" + id,
                "Test Store " + id,
                "Test Address",
                null,
                "Test City",
                "Andhra Pradesh",
                "535128",
                latitude == null ? null : new BigDecimal(latitude),
                longitude == null ? null : new BigDecimal(longitude),
                new BigDecimal(radius),
                onlineEnabled,
                status,
                "Asia/Kolkata",
                "37ABCDE1234F1Z5"
        );
    }

    @Test
    void shouldReturnEligibleStoresSortedByNearestDistance() {

        // Test-only delivery coordinates.
        BigDecimal deliveryLatitude = new BigDecimal("18.3088198");
        BigDecimal deliveryLongitude = new BigDecimal("83.5667106");

        OnlineStoreResponse nearestStore = store(
                1L, "ACTIVE", true,
                "18.3088198", "83.5667106", "5.00"
        );

        OnlineStoreResponse secondNearestStore = store(
                2L, "ACTIVE", true,
                "18.3188198", "83.5667106", "5.00"
        );

        OnlineStoreResponse outsideRadiusStore = store(
                3L, "ACTIVE", true,
                "18.4000000", "83.5667106", "5.00"
        );

        OnlineStoreResponse inactiveStore = store(
                4L, "INACTIVE", true,
                "18.3090000", "83.5667106", "5.00"
        );

        OnlineStoreResponse onlineDisabledStore = store(
                5L, "ACTIVE", false,
                "18.3090000", "83.5667106", "5.00"
        );

        when(storeServiceClient.getOnlineEligibleStores())
                .thenReturn(List.of(
                        secondNearestStore,
                        outsideRadiusStore,
                        inactiveStore,
                        onlineDisabledStore,
                        nearestStore
                ));

        List<OnlineStoreSelectionService.StoreCandidate> result =
                service.findEligibleStores(
                        deliveryLatitude,
                        deliveryLongitude
                );

        assertEquals(2, result.size());

        assertEquals(1L, result.get(0).store().id());
        assertEquals(2L, result.get(1).store().id());

        assertEquals(
                new BigDecimal("0.00"),
                result.get(0).distanceKm()
        );

        assertTrue(
                result.get(0).distanceKm()
                        .compareTo(result.get(1).distanceKm()) < 0
        );

        verify(storeServiceClient, times(1))
                .getOnlineEligibleStores();
    }

    @Test
    void shouldRejectMissingDeliveryCoordinates() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findEligibleStores(null, null)
        );

        verifyNoInteractions(storeServiceClient);
    }

    @Test
    void shouldRejectInvalidDeliveryCoordinates() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findEligibleStores(
                        new BigDecimal("91"),
                        new BigDecimal("83.5667106")
                )
        );

        verifyNoInteractions(storeServiceClient);
    }

    @Test
    void shouldReturnEmptyListWhenNoStoreIsEligible() {

        when(storeServiceClient.getOnlineEligibleStores())
                .thenReturn(List.of(
                        store(
                                1L, "ACTIVE", true,
                                "18.4000000", "83.5667106", "5.00"
                        )
                ));

        List<OnlineStoreSelectionService.StoreCandidate> result =
                service.findEligibleStores(
                        new BigDecimal("18.3088198"),
                        new BigDecimal("83.5667106")
                );

        assertTrue(result.isEmpty());
    }
}
