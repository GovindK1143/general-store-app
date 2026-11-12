
package com.storeservice.controller;

import com.storeservice.dto.InternalStoreResponse;
import com.storeservice.service.StoreService;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/stores")
@RequiredArgsConstructor
public class InternalStoreController {

    private final StoreService storeService;

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('INVENTORY_SERVICE')")
    public ResponseEntity<InternalStoreResponse> getStoreById(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                storeService.getStoreForInventory(id)
        );
    }
}
