
package com.productservice.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductUpdateRequest {

    @Size(max = 150)
    private String name;

    @Size(max = 100)
    private String brand;

    @Size(max = 100)
    private String category;

    @Size(max = 1000)
    private String description;

    @Size(max = 500)
    private String imageUrl;

    @Size(max = 50)
    private String unit;

    @PositiveOrZero(message = "MRP cannot be negative")
    private Double mrp;

    @PositiveOrZero(message = "Selling price cannot be negative")
    private Double sellingPrice;

    @PositiveOrZero(message = "Stock cannot be negative")
    private Integer stock;

    private Boolean active;

    private Boolean featured;

    @PositiveOrZero(message = "Featured order cannot be negative")
    private Integer featuredOrder;

    @Size(max = 60)
    private String sku;

    @Size(max = 100)
    private String barcode;

    @Size(max = 30)
    private String hsnCode;

    @Size(max = 40)
    private String taxCategoryCode;

    @DecimalMin(value = "0.00", message = "GST rate cannot be negative")
    @DecimalMax(value = "100.00", message = "GST rate cannot exceed 100")
    private BigDecimal gstRate;

    private Boolean sellingPriceIncludesGst;
}
