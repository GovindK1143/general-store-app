package com.orderservice.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderservice.client.InventoryServiceClient;
import com.orderservice.model.Order;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class InventoryReservationCommitServiceTest {

    private InventoryServiceClient inventoryServiceClient;

    private InventoryReservationCommitService service;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String SERVICE_KEY = "test-service-key";

    private static final Long ORDER_ID = 100L;

    private static final Long RESERVATION_ID = 200L;

    @BeforeEach
    void setUp() {

        inventoryServiceClient = mock(InventoryServiceClient.class);

        service = new InventoryReservationCommitService(
                inventoryServiceClient,
                SERVICE_KEY
        );
    }

    @Test
    void shouldRenewAndCommitReservationSuccessfully() throws Exception {

        Order order = createOrder();

        JsonNode renewalResponse = objectMapper.readTree(
                """
                {
                  "id": 200,
                  "status": "RESERVED"
                }
                """
        );

        JsonNode commitResponse = objectMapper.readTree(
                """
                {
                  "id": 200,
                  "status": "COMMITTED"
                }
                """
        );

        when(inventoryServiceClient.renewOnlineOrderReservation(
                RESERVATION_ID,
                SERVICE_KEY
        )).thenReturn(renewalResponse);

        when(inventoryServiceClient.commitOnlineOrderReservation(
                RESERVATION_ID,
                SERVICE_KEY
        )).thenReturn(commitResponse);

        assertDoesNotThrow(
                () -> service.commitReservation(order)
        );

        verify(inventoryServiceClient).renewOnlineOrderReservation(
                RESERVATION_ID,
                SERVICE_KEY
        );

        verify(inventoryServiceClient).commitOnlineOrderReservation(
                RESERVATION_ID,
                SERVICE_KEY
        );
    }

    @Test
    void shouldSkipCommitWhenReservationAlreadyCommitted()
            throws Exception {

        Order order = createOrder();

        JsonNode renewalResponse = objectMapper.readTree(
                """
                {
                  "id": 200,
                  "status": "COMMITTED"
                }
                """
        );

        when(inventoryServiceClient.renewOnlineOrderReservation(
                RESERVATION_ID,
                SERVICE_KEY
        )).thenReturn(renewalResponse);

        assertDoesNotThrow(
                () -> service.commitReservation(order)
        );

        verify(inventoryServiceClient).renewOnlineOrderReservation(
                RESERVATION_ID,
                SERVICE_KEY
        );

        verify(inventoryServiceClient, never())
                .commitOnlineOrderReservation(
                        anyLong(),
                        anyString()
                );
    }

    @Test
    void shouldRejectOrderWithoutReservationId() {

        Order order = new Order();
        order.setId(ORDER_ID);

        assertThrows(
                IllegalStateException.class,
                () -> service.commitReservation(order)
        );

        verifyNoInteractions(inventoryServiceClient);
    }

    @Test
    void shouldRejectReservationWhenRenewalReturnsUnexpectedStatus()
            throws Exception {

        Order order = createOrder();

        JsonNode renewalResponse = objectMapper.readTree(
                """
                {
                  "id": 200,
                  "status": "EXPIRED"
                }
                """
        );

        when(inventoryServiceClient.renewOnlineOrderReservation(
                RESERVATION_ID,
                SERVICE_KEY
        )).thenReturn(renewalResponse);

        assertThrows(
                IllegalStateException.class,
                () -> service.commitReservation(order)
        );

        verify(inventoryServiceClient, never())
                .commitOnlineOrderReservation(
                        anyLong(),
                        anyString()
                );
    }

    private Order createOrder() {

        Order order = new Order();

        order.setId(ORDER_ID);
        order.setReservationId(RESERVATION_ID);

        return order;
    }
}
