package com.storeservice.dto;

import java.time.LocalDateTime;

import com.storeservice.model.EmployeeDesignation;

import jakarta.validation.constraints.NotNull;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class StoreEmployeeRequest {

    @NotNull(message = "User ID is required")
    private Long userId;

    @NotNull(message = "Designation is required")
    private EmployeeDesignation designation;

    private LocalDateTime joinedAt;
}