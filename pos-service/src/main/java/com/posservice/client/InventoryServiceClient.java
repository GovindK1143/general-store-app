package com.posservice.client;

import com.posservice.dto.InventoryAvailabilityResponse;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@FeignClient(
        name = "INVENTORY-SERVICE",
        contextId = "posInventoryServiceClient"
)
public interface InventoryServiceClient {

    @GetMapping(
            "/internal/inventory/pos-sales/stores/{storeId}/products/availability"
    )
    List<InventoryAvailabilityResponse> getProductAvailability(

            @PathVariable("storeId")
            Long storeId,

            @RequestParam("productIds")
            List<Long> productIds,

            @RequestHeader("X-QuickMart-Service-Key")
            String serviceKey
    );
}