package com.posservice.client;

import java.util.List;

import com.posservice.dto.InventoryAvailabilityResponse;
import com.posservice.dto.PosStockBatchSaleRequest;
import com.posservice.dto.PosStockBatchSaleResponse;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(
        name = "INVENTORY-SERVICE",
        contextId = "posInventoryServiceClient"
)
public interface InventoryServiceClient {

    @GetMapping(
            "/internal/inventory/pos-sales/stores/{storeId}/products/availability"
    )
    List<InventoryAvailabilityResponse> getProductAvailability(
            @PathVariable("storeId") Long storeId,
            @RequestParam("productIds") List<Long> productIds,
            @RequestHeader("X-QuickMart-Service-Key") String serviceKey
    );

    @PostMapping(
            "/internal/inventory/pos-sales/stores/{storeId}/transactions/{posTransactionId}/deduct"
    )
    PosStockBatchSaleResponse deductPosSaleBatch(
            @PathVariable("storeId") Long storeId,
            @PathVariable("posTransactionId") Long posTransactionId,
            @RequestHeader("X-QuickMart-Service-Key") String serviceKey,
            @RequestHeader("X-Idempotency-Key") String idempotencyKey,
            @RequestBody PosStockBatchSaleRequest request
    );
}