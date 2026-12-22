package com.employeeauth.controller;

import java.util.Map;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.employeeauth.dto.EmployeeLoginRequest;
import com.employeeauth.dto.EmployeeLoginResponse;
import com.employeeauth.dto.EmployeeLogoutRequest;
import com.employeeauth.dto.EmployeePrincipal;
import com.employeeauth.dto.EmployeeRefreshRequest;
import com.employeeauth.service.EmployeeAuthService;

@RestController
@RequestMapping("/employee-auth")
public class EmployeeAuthController {

    private final EmployeeAuthService employeeAuthService;

    public EmployeeAuthController(
            EmployeeAuthService employeeAuthService) {
        this.employeeAuthService = employeeAuthService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(
            @Valid @RequestBody EmployeeLoginRequest request) {

        EmployeeLoginResponse response =
                employeeAuthService.login(
                        request.getEmail(),
                        request.getPassword()
                );

        return ResponseEntity.ok(
                Map.of(
                        "success", true,
                        "message", "Employee login successful",
                        "data", response
                )
        );
    }

    @PostMapping("/refresh")
    public ResponseEntity<Map<String, Object>> refresh(
            @Valid @RequestBody EmployeeRefreshRequest request) {

        EmployeeLoginResponse response =
                employeeAuthService.refresh(
                        request.getRefreshToken()
                );

        return ResponseEntity.ok(
                Map.of(
                        "success", true,
                        "message", "Token refreshed successfully",
                        "data", response
                )
        );
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(
            @Valid @RequestBody EmployeeLogoutRequest request) {

        employeeAuthService.logout(
                request.getRefreshToken()
        );

        return ResponseEntity.ok(
                Map.of(
                        "success", true,
                        "message", "Employee logged out successfully"
                )
        );
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(
            Authentication authentication) {

        EmployeePrincipal principal =
                (EmployeePrincipal) authentication.getPrincipal();

        return ResponseEntity.ok(
                Map.of(
                        "success", true,
                        "data", Map.of(
                                "employeeAccountId",
                                principal.getEmployeeAccountId(),
                                "email",
                                principal.getEmail(),
                                "role",
                                principal.getRole()
                        )
                )
        );
    }
}
