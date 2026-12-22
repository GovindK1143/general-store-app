
package com.inventoryservice.controller;

import com.inventoryservice.dto.InventoryAvailabilityResponse;
import com.inventoryservice.service.PosInventoryAvailabilityService;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/internal/inventory/pos-sales")
@RequiredArgsConstructor
@PreAuthorize("hasRole('POS_SERVICE')")
public class InternalPosInventoryAvailabilityController {

    private final PosInventoryAvailabilityService availabilityService;

    @GetMapping("/stores/{storeId}/products/availability")
    public ResponseEntity<List<InventoryAvailabilityResponse>>
    getProductAvailability(
            @PathVariable Long storeId,
            @RequestParam List<Long> productIds) {

        return ResponseEntity.ok(
                availabilityService.getAvailability(
                        storeId,
                        productIds
                )
        );
    }
}
