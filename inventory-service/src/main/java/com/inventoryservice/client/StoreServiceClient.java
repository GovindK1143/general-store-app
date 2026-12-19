package com.inventoryservice.client;

import com.inventoryservice.dto.StoreServiceResponse;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(
        name = "STORE-SERVICE",
        contextId = "storeServiceClient"
)
public interface StoreServiceClient {

    // Existing ADMIN/JWT-based lookup.
    @GetMapping("/stores/{id}")
    StoreServiceResponse getStoreById(
            @PathVariable("id") Long id,
            @RequestHeader(HttpHeaders.AUTHORIZATION)
            String authorization
    );

    // Internal Inventory Service lookup.
    @GetMapping("/internal/stores/{id}")
    StoreServiceResponse getStoreByIdInternal(
            @PathVariable("id") Long id,
            @RequestHeader("X-QuickMart-Service-Key")
            String serviceKey
    );

    // POS-only store status lookup authenticated with the dedicated POS key.
    @GetMapping("/internal/stores/pos/{id}")
    StoreServiceResponse getStoreByIdForPos(
            @PathVariable("id") Long id,
            @RequestHeader("X-QuickMart-Service-Key") String serviceKey
    );
}