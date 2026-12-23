package com.posservice.client;

import com.posservice.dto.InternalEmployeeAssignmentResponse;
import com.posservice.dto.InternalStoreResponse;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(
        name = "STORE-SERVICE",
        contextId = "posStoreServiceClient"
)
public interface StoreServiceClient {

    @GetMapping(
            "/internal/stores/employees/employee-account/{employeeAccountId}/assignment"
    )
    InternalEmployeeAssignmentResponse getActiveEmployeeAssignmentByEmployeeAccount(
            @PathVariable("employeeAccountId") Long employeeAccountId,
            @RequestHeader("X-QuickMart-Service-Key") String serviceKey
    );

    @GetMapping("/internal/stores/pos/{storeId}")
    InternalStoreResponse getStoreForPos(
            @PathVariable("storeId") Long storeId,
            @RequestHeader("X-QuickMart-Service-Key") String serviceKey
    );
}