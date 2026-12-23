package com.employeeauth.dto;

import com.employeeauth.model.EmployeeRole;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record InternalEmployeeAccountCreateRequest(

        @NotBlank(message = "Employee name is required")
        @Size(max = 100)
        String name,

        @NotBlank(message = "Employee email is required")
        @Email(message = "Enter a valid employee email")
        @Size(max = 150)
        String email,

        @NotBlank(message = "Temporary password is required")
        @Size(min = 8, max = 100)
        String password,

        @NotNull(message = "Employee role is required")
        EmployeeRole role

) {
}
