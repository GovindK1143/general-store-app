
package com.orderservice.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.orderservice.client.InventoryServiceClient;
import com.orderservice.model.Order;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class InventoryReservationCommitService {

    private final InventoryServiceClient inventoryServiceClient;
    private final String inventoryServiceKey;

    public InventoryReservationCommitService(
            InventoryServiceClient inventoryServiceClient,
            @Value("${quickmart.security.internal.inventory-service-key}")
            String inventoryServiceKey
    ) {
        this.inventoryServiceClient = inventoryServiceClient;
        this.inventoryServiceKey = inventoryServiceKey;
    }

    /**
     * Renews and commits the inventory reservation
     * associated with an online order.
     *
     * The order must only be confirmed after Inventory
     * Service explicitly reports COMMITTED.
     */
    public void commitReservation(Order order) {

        if (order == null || order.getId() == null) {
            throw new IllegalArgumentException(
                    "Valid order is required for inventory commitment"
            );
        }

        if (order.getReservationId() == null) {
            throw new IllegalStateException(
                    "Paid order has no inventory reservation. orderId="
                            + order.getId()
            );
        }

        Long reservationId = order.getReservationId();

        // Step 1: Renew reservation.

        JsonNode renewalResponse =
                inventoryServiceClient.renewOnlineOrderReservation(
                        reservationId,
                        inventoryServiceKey
                );

        validateReservationResponse(
                renewalResponse,
                reservationId,
                "renewal"
        );

        String renewalStatus =
                renewalResponse.path("status").asText("");

        // Inventory may already have committed successfully
        // during a previous attempt.
        if ("COMMITTED".equalsIgnoreCase(renewalStatus)) {

            log.info(
                    "Inventory reservation already committed. " +
                            "orderId={}, reservationId={}",
                    order.getId(),
                    reservationId
            );

            return;
        }

        if (!"RESERVED".equalsIgnoreCase(renewalStatus)) {
            throw new IllegalStateException(
                    "Reservation cannot be committed after renewal. " +
                            "reservationId=" + reservationId +
                            ", status=" + renewalStatus
            );
        }

        // Step 2: Commit reservation.

        JsonNode commitResponse =
                inventoryServiceClient.commitOnlineOrderReservation(
                        reservationId,
                        inventoryServiceKey
                );

        validateReservationResponse(
                commitResponse,
                reservationId,
                "commit"
        );

        String committedStatus =
                commitResponse.path("status").asText("");

        if (!"COMMITTED".equalsIgnoreCase(committedStatus)) {
            throw new IllegalStateException(
                    "Inventory Service did not commit the reservation. " +
                            "reservationId=" + reservationId +
                            ", status=" + committedStatus
            );
        }

        log.info(
                "Inventory reservation committed successfully. " +
                        "orderId={}, reservationId={}",
                order.getId(),
                reservationId
        );
    }

    /**
     * Validates the Inventory Service response.
     */
    private void validateReservationResponse(
            JsonNode response,
            Long expectedReservationId,
            String operation
    ) {

        if (response == null
                || response.path("id").asLong(0)
                != expectedReservationId) {

            throw new IllegalStateException(
                    "Inventory Service returned an invalid reservation "
                            + operation + " response. reservationId="
                            + expectedReservationId
            );
        }
    }
}
