package com.orderservice.dto;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Feign projection of Product Service's product response.
 * New GST fields are nullable so older product responses remain deserializable.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductResponse {

    private Long id;
    private String name;
    private String brand;
    private String category;
    private String description;
    private String imageUrl;
    private String unit;
    private Double mrp;
    private Double sellingPrice;
    private Integer stock;
    private Boolean active;

    private Boolean featured;
    private Integer featuredOrder;
    private String sku;
    private String barcode;
    private String hsnCode;
    private String taxCategoryCode;
    private BigDecimal gstRate;
    private Boolean sellingPriceIncludesGst;
}
