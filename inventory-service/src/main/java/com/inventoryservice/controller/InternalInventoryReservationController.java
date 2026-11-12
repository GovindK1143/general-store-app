
package com.inventoryservice.controller;

import com.inventoryservice.dto.InventoryReservationRequest;
import com.inventoryservice.dto.InventoryReservationResponse;
import com.inventoryservice.service.InventoryReservationService;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/inventory/reservations")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ORDER_SERVICE')")
public class InternalInventoryReservationController {

    private final InventoryReservationService reservationService;

    // Create an inventory reservation for an online order.
    @PostMapping
    public ResponseEntity<InventoryReservationResponse> createReservation(
            @Valid @RequestBody InventoryReservationRequest request) {

        InventoryReservationResponse response =
                reservationService.createOnlineOrderReservation(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    // Commit inventory after confirmed successful payment.
    @PostMapping("/{reservationId}/commit")
    public ResponseEntity<InventoryReservationResponse> commitReservation(
            @PathVariable Long reservationId) {

        return ResponseEntity.ok(
                reservationService.commitOnlineOrderReservation(
                        reservationId
                )
        );
    }

    // Release inventory after confirmed terminal cancellation.
    @PostMapping("/{reservationId}/release")
    public ResponseEntity<InventoryReservationResponse> releaseReservation(
            @PathVariable Long reservationId) {

        return ResponseEntity.ok(
                reservationService.releaseOnlineOrderReservation(
                        reservationId
                )
        );
    }


    // =========================================================
    // RENEW / REACTIVATE ONLINE ORDER RESERVATION
    // =========================================================

    @PostMapping("/{reservationId}/renew")
    public ResponseEntity<InventoryReservationResponse>
    renewOnlineOrderReservation(
            @PathVariable Long reservationId) {

        return ResponseEntity.ok(
                reservationService.renewOnlineOrderReservation(
                        reservationId
                )
        );
    }

}
