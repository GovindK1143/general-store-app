package com.storeservice.client;

import com.storeservice.dto.EmployeeAuthAccountCreateRequest;
import com.storeservice.dto.EmployeeAuthAccountResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(
        name = "employee-auth-service",
        configuration = EmployeeAuthFeignConfig.class
)
public interface EmployeeAuthClient {

    @PostMapping("/internal/employee-accounts")
    EmployeeAuthAccountResponse createEmployeeAccount(
            @RequestBody EmployeeAuthAccountCreateRequest request
    );

    @DeleteMapping("/internal/employee-accounts/{employeeAccountId}")
    void deleteEmployeeAccount(
            @PathVariable("employeeAccountId") Long employeeAccountId
    );
}