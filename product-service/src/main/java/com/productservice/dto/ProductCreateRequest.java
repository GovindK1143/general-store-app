
package com.productservice.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductCreateRequest {

    @NotBlank(message = "Product name is required")
    @Size(max = 150)
    private String name;

    @Size(max = 100)
    private String brand;

    @NotBlank(message = "Product category is required")
    @Size(max = 100)
    private String category;

    @Size(max = 1000)
    private String description;

    @Size(max = 500)
    private String imageUrl;

    @Size(max = 50)
    private String unit;

    @NotNull(message = "MRP is required")
    @PositiveOrZero(message = "MRP cannot be negative")
    private Double mrp;

    @NotNull(message = "Selling price is required")
    @PositiveOrZero(message = "Selling price cannot be negative")
    private Double sellingPrice;

    @PositiveOrZero(message = "Stock cannot be negative")
    private Integer stock = 0;

    private Boolean active = true;

    private Boolean featured = false;

    @PositiveOrZero(message = "Featured order cannot be negative")
    private Integer featuredOrder = 0;

    // SKU is mandatory for all newly created products.
    @NotBlank(message = "SKU is required")
    @Size(max = 60)
    private String sku;

    // Barcode is optional.
    @Size(max = 100)
    private String barcode;

    @Size(max = 30)
    private String hsnCode;

    @Size(max = 40)
    private String taxCategoryCode;

    // GST rate is mandatory, including a legitimate 0% rate.
    @NotNull(message = "GST rate is required")
    @DecimalMin(value = "0.00", message = "GST rate cannot be negative")
    @DecimalMax(value = "100.00", message = "GST rate cannot exceed 100")
    private BigDecimal gstRate;

    private Boolean sellingPriceIncludesGst = true;
}
