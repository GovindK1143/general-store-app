
package com.orderservice.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.orderservice.dto.InventoryReservationRequest;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "inventory-service")
public interface InventoryServiceClient {

    String INTERNAL_SERVICE_KEY_HEADER = "X-QuickMart-Service-Key";

    /*
     * Create an online order inventory reservation.
     */
    @PostMapping("/internal/inventory/reservations")
    JsonNode createOnlineOrderReservation(
            @RequestBody InventoryReservationRequest request,
            @RequestHeader(INTERNAL_SERVICE_KEY_HEADER)
            String serviceKey
    );

    /*
     * Commit reserved inventory after successful payment.
     */
    @PostMapping(
            "/internal/inventory/reservations/{reservationId}/commit"
    )
    JsonNode commitOnlineOrderReservation(
            @PathVariable("reservationId") Long reservationId,
            @RequestHeader(INTERNAL_SERVICE_KEY_HEADER)
            String serviceKey
    );

    /*
     * Release reserved inventory after terminal order cancellation.
     */
    @PostMapping(
            "/internal/inventory/reservations/{reservationId}/release"
    )
    JsonNode releaseOnlineOrderReservation(
            @PathVariable("reservationId") Long reservationId,
            @RequestHeader(INTERNAL_SERVICE_KEY_HEADER)
            String serviceKey
    );

    @PostMapping("/internal/inventory/reservations/{reservationId}/renew")
    JsonNode renewOnlineOrderReservation(
            @PathVariable("reservationId") Long reservationId,
            @RequestHeader(INTERNAL_SERVICE_KEY_HEADER) String serviceKey
    );
}
