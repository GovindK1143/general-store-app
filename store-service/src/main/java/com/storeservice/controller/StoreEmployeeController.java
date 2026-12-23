package com.storeservice.controller;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.storeservice.dto.StoreEmployeeRequest;
import com.storeservice.dto.StoreEmployeeResponse;
import com.storeservice.dto.StoreEmployeeUpdateRequest;
import com.storeservice.dto.StoreEmployeeStatusRequest;
import com.storeservice.security.StoreUserPrincipal;
import com.storeservice.service.StoreEmployeeService;

import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class StoreEmployeeController {

    private final StoreEmployeeService employeeService;

    @PostMapping("/stores/employees/super-admin/link-self")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<StoreEmployeeResponse> linkSuperAdminProfile(
            Authentication authentication) {

        StoreUserPrincipal principal =
                (StoreUserPrincipal) authentication.getPrincipal();

        return ResponseEntity.ok(
                employeeService.linkSuperAdminProfile(
                        principal.getEmployeeAccountId(),
                        principal.getUsername()
                )
        );
    }

    @GetMapping("/stores/employees")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<StoreEmployeeResponse>> getAllEmployees() {

        return ResponseEntity.ok(employeeService.getAllEmployees());
    }

    /**
     * Creates an Employee Auth account and Store Employee profile.
     */
    @PostMapping("/stores/{storeId}/employees")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<StoreEmployeeResponse> assignEmployee(
            @PathVariable Long storeId,
            @Valid @RequestBody StoreEmployeeRequest request) {

        StoreEmployeeResponse response =
                employeeService.assignEmployee(storeId, request);

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/stores/{storeId}/employees")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<StoreEmployeeResponse>> getEmployeesByStore(
            @PathVariable Long storeId) {

        return ResponseEntity.ok(
                employeeService.getEmployeesByStore(storeId)
        );
    }

    @GetMapping("/stores/employees/{employeeId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<StoreEmployeeResponse> getEmployeeById(
            @PathVariable Long employeeId) {

        return ResponseEntity.ok(
                employeeService.getEmployeeById(employeeId)
        );
    }

    @PutMapping("/stores/employees/{employeeId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<StoreEmployeeResponse> updateEmployee(
            @PathVariable Long employeeId,
            @Valid @RequestBody StoreEmployeeUpdateRequest request) {

        return ResponseEntity.ok(
                employeeService.updateEmployee(employeeId, request)
        );
    }

    @PatchMapping("/stores/employees/{employeeId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<StoreEmployeeResponse> updateEmploymentStatus(
            @PathVariable Long employeeId,
            @Valid @RequestBody StoreEmployeeStatusRequest request) {

        return ResponseEntity.ok(
                employeeService.updateEmploymentStatus(employeeId, request)
        );
    }
}