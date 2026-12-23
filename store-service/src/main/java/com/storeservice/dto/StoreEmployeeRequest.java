package com.storeservice.dto;

import java.time.LocalDateTime;

import com.storeservice.model.EmployeeDesignation;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class StoreEmployeeRequest {

    @NotBlank(message = "Employee name is required")
    @Size(max = 100)
    private String name;

    @NotBlank(message = "Employee email is required")
    @Email(message = "Enter a valid employee email")
    @Size(max = 150)
    private String email;

    @NotBlank(message = "Temporary password is required")
    @Size(min = 8, max = 100)
    private String temporaryPassword;

    @NotNull(message = "Designation is required")
    private EmployeeDesignation designation;

    /*
     * Optional. Supply this only when linking a newly created
     * Employee Auth account to an existing Store Employee profile.
     */
    private Long existingEmployeeProfileId;

    private LocalDateTime joinedAt;
}