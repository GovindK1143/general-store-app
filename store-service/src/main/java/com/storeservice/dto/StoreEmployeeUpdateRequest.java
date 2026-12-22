package com.storeservice.dto;

import com.storeservice.model.EmployeeDesignation;

import jakarta.validation.constraints.NotNull;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class StoreEmployeeUpdateRequest {

    @NotNull(message = "Store ID is required")
    private Long storeId;

    @NotNull(message = "Designation is required")
    private EmployeeDesignation designation;
}