package com.employeeauth.controller;

import com.employeeauth.dto.InternalEmployeeAccountCreateRequest;
import com.employeeauth.dto.InternalEmployeeAccountResponse;
import com.employeeauth.service.EmployeeAuthService;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/employee-accounts")
public class InternalEmployeeAccountController {

    private final EmployeeAuthService employeeAuthService;

    @PostMapping
    public ResponseEntity<InternalEmployeeAccountResponse> create(
            @Valid @RequestBody
            InternalEmployeeAccountCreateRequest request) {

        InternalEmployeeAccountResponse response =
                employeeAuthService.createInternalAccount(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @DeleteMapping("/{employeeAccountId}")
    public ResponseEntity<Void> delete(
            @PathVariable Long employeeAccountId) {

        employeeAuthService.deleteInternalAccount(employeeAccountId);

        return ResponseEntity.noContent().build();
    }
}
