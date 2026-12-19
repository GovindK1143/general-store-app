package com.posservice.dto;

public record PosProductStockResponse(

        ProductCatalogResponse product,

        InventoryAvailabilityResponse inventory

) {
}