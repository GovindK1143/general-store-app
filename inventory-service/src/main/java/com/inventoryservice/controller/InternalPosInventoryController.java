package com.inventoryservice.controller;

import com.inventoryservice.dto.InventoryResponse;
import com.inventoryservice.dto.PosStockSaleRequest;
import com.inventoryservice.service.InventoryService;
import com.inventoryservice.dto.PosStockBatchSaleRequest;
import com.inventoryservice.dto.PosStockBatchSaleResponse;
import org.springframework.web.bind.annotation.RequestHeader;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/inventory/pos-sales")
@RequiredArgsConstructor
@PreAuthorize("hasRole('POS_SERVICE')")
public class InternalPosInventoryController {
    private final InventoryService inventoryService;

    @PostMapping("/stores/{storeId}/products/{productId}")
    public ResponseEntity<InventoryResponse> deductPosSaleStock(
            @PathVariable Long storeId,
            @PathVariable Long productId,
            @Valid @RequestBody PosStockSaleRequest request) {
        return ResponseEntity.ok(inventoryService.deductPosSaleStock(storeId, productId, request));
    }

    @PostMapping("/stores/{storeId}/transactions/{posTransactionId}/deduct")
    public ResponseEntity<PosStockBatchSaleResponse> deductPosSaleBatch(
            @PathVariable Long storeId,
            @PathVariable Long posTransactionId,
            @RequestHeader("X-Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PosStockBatchSaleRequest request) {

        return ResponseEntity.ok(
                inventoryService.deductPosSaleStockBatch(
                        storeId,
                        posTransactionId,
                        idempotencyKey,
                        request
                )
        );
    }
}