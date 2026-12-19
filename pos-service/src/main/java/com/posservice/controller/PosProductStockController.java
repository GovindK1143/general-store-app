package com.posservice.controller;

import com.posservice.dto.PosProductStockResponse;

import com.posservice.security.PosUserPrincipal;

import com.posservice.service.PosProductStockService;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/pos/products/stock")
@RequiredArgsConstructor
public class PosProductStockController {

    private final PosProductStockService productStockService;

    // Search products and retrieve stock for the selected store.
    @GetMapping("/search")
    public ResponseEntity<List<PosProductStockResponse>> searchProducts(

            @AuthenticationPrincipal PosUserPrincipal principal,

            @RequestParam Long storeId,

            @RequestParam String keyword) {

        return ResponseEntity.ok(
                productStockService.searchProducts(
                        principal,
                        storeId,
                        keyword
                )
        );
    }

    // Retrieve one product with its selected-store stock.
    @GetMapping("/{productId}")
    public ResponseEntity<PosProductStockResponse> getProductById(

            @AuthenticationPrincipal PosUserPrincipal principal,

            @RequestParam Long storeId,

            @PathVariable Long productId) {

        return ResponseEntity.ok(
                productStockService.getProductById(
                        principal,
                        storeId,
                        productId
                )
        );
    }

    // Scan SKU or barcode and retrieve selected-store stock.
    @GetMapping("/lookup")
    public ResponseEntity<PosProductStockResponse> lookupProduct(

            @AuthenticationPrincipal PosUserPrincipal principal,

            @RequestParam Long storeId,

            @RequestParam String code) {

        return ResponseEntity.ok(
                productStockService.lookupProduct(
                        principal,
                        storeId,
                        code
                )
        );
    }
}