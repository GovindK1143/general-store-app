package com.inventoryservice.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record PosStockBatchSaleRequest(

        @NotNull
        @Positive
        Long employeeAccountId,

        @NotEmpty
        @Size(max = 100)
        List<@Valid PosStockSaleItemRequest> items

) {
}