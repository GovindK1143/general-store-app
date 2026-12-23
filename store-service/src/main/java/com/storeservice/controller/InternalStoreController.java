package com.storeservice.controller;

import com.storeservice.dto.InternalStoreResponse;
import com.storeservice.dto.InternalEmployeeAssignmentResponse;
import com.storeservice.service.StoreEmployeeService;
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
    private final StoreEmployeeService storeEmployeeService;

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('INVENTORY_SERVICE')")
    public ResponseEntity<InternalStoreResponse> getStoreById(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                storeService.getStoreForInventory(id)
        );
    }

    @GetMapping("/pos/{id}")
    @PreAuthorize("hasRole('POS_SERVICE')")
    public ResponseEntity<InternalStoreResponse> getStoreForPos(@PathVariable Long id) {
        return ResponseEntity.ok(storeService.getStoreForInventory(id));
    }

    @GetMapping("/employees/{userId}/assignment")
    @PreAuthorize("hasRole('POS_SERVICE')")
    public ResponseEntity<InternalEmployeeAssignmentResponse> getActiveEmployeeAssignment(
            @PathVariable Long userId) {
        return ResponseEntity.ok(storeEmployeeService.getActiveAssignmentByUserId(userId));
    }


    @GetMapping("/employees/employee-account/{employeeAccountId}/assignment")
    @PreAuthorize("hasRole('POS_SERVICE')")
    public ResponseEntity<InternalEmployeeAssignmentResponse> getActiveEmployeeAssignmentByEmployeeAccount(
            @PathVariable Long employeeAccountId) {
        return ResponseEntity.ok(
                storeEmployeeService.getActiveAssignmentByEmployeeAccountId(employeeAccountId));
    }

}