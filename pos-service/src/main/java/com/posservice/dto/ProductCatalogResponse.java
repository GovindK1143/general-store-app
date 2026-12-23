package com.posservice.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProductCatalogResponse(
        Long id,
        String name,
        String brand,
        String category,
        String description,
        String imageUrl,
        String unit,
        BigDecimal mrp,
        BigDecimal sellingPrice,
        Integer stock,
        Boolean active,
        Boolean featured,
        Integer featuredOrder,
        String sku,
        String barcode,
        String hsnCode,
        String taxCategoryCode,
        BigDecimal gstRate,
        Boolean sellingPriceIncludesGst
) {
}
