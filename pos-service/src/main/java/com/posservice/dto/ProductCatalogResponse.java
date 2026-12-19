package com.posservice.dto;

import java.math.BigDecimal;

public record ProductCatalogResponse(
        Long id, String name, String brand, String category, String description,
        String imageUrl, String unit, Double mrp, Double sellingPrice, Integer stock,
        Boolean active, Boolean featured, Integer featuredOrder, String sku,
        String barcode, String hsnCode, String taxCategoryCode, BigDecimal gstRate,
        Boolean sellingPriceIncludesGst
) {}
