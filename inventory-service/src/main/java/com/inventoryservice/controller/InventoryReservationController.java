
package com.inventoryservice.controller;

import jakarta.validation.Valid;

import com.inventoryservice.dto.InventoryReservationRequest;
import com.inventoryservice.dto.InventoryReservationResponse;
import com.inventoryservice.security.InventoryUserPrincipal;
import com.inventoryservice.service.InventoryReservationService;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/inventory/reservations")
@RequiredArgsConstructor
public class InventoryReservationController {

    private final InventoryReservationService reservationService;


    // Create reservation for an online order or POS sale.
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<InventoryReservationResponse> createReservation(

            @Valid @RequestBody InventoryReservationRequest request,

            @AuthenticationPrincipal
            InventoryUserPrincipal principal,

            @RequestHeader(HttpHeaders.AUTHORIZATION)
            String authorization) {

        InventoryReservationResponse response =
                reservationService.createReservation(
                        request,
                        principal.userId(),
                        authorization
                );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }


    // Get reservation details.
    @GetMapping("/{reservationId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<InventoryReservationResponse> getReservation(

            @PathVariable Long reservationId) {

        return ResponseEntity.ok(
                reservationService.getReservation(reservationId)
        );
    }


    // Commit reserved stock after successful payment or POS completion.
    @PostMapping("/{reservationId}/commit")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<InventoryReservationResponse> commitReservation(

            @PathVariable Long reservationId,

            @AuthenticationPrincipal
            InventoryUserPrincipal principal) {

        return ResponseEntity.ok(
                reservationService.commitReservation(
                        reservationId,
                        principal.userId()
                )
        );
    }


    // Release stock after failed payment or cancellation.
    @PostMapping("/{reservationId}/release")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<InventoryReservationResponse> releaseReservation(

            @PathVariable Long reservationId,

            @AuthenticationPrincipal
            InventoryUserPrincipal principal) {

        return ResponseEntity.ok(
                reservationService.releaseReservation(
                        reservationId,
                        principal.userId()
                )
        );
    }
}
