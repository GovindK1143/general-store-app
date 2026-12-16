package com.productservice.model;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Product name is required")
    @Size(max = 150, message = "Product name cannot exceed 150 characters")
    @Column(nullable = false, length = 150)
    private String name;

    @Size(max = 100, message = "Brand cannot exceed 100 characters")
    @Column(length = 100)
    private String brand;

    @NotBlank(message = "Product category is required")
    @Size(max = 100, message = "Product category cannot exceed 100 characters")
    @Column(nullable = false, length = 100)
    private String category;

    @Size(max = 1000, message = "Description cannot exceed 1000 characters")
    @Column(length = 1000)
    private String description;

    @Size(max = 500, message = "Image URL cannot exceed 500 characters")
    @Column(length = 500)
    private String imageUrl;

    @Size(max = 50, message = "Unit cannot exceed 50 characters")
    @Column(length = 50)
    private String unit;

    @PositiveOrZero(message = "MRP cannot be negative")
    @Column(nullable = false)
    private Double mrp;

    @PositiveOrZero(message = "Selling price cannot be negative")
    @Column(nullable = false)
    private Double sellingPrice;

    @PositiveOrZero(message = "Stock cannot be negative")
    @Column(nullable = false)
    private Integer stock;

    @Column(nullable = false)
    private Boolean active = true;

    // =========================================================
    // PRODUCT IDENTIFICATION
    // =========================================================

    // Mandatory for newly created products.
    // Existing products may temporarily have NULL SKU.
    @Size(max = 60, message = "SKU cannot exceed 60 characters")
    @Column(name = "sku", length = 60, unique = true)
    private String sku;

    // Optional manufacturer barcode.
    // Must be unique when provided.
    @Size(max = 100, message = "Barcode cannot exceed 100 characters")
    @Column(name = "barcode", length = 100, unique = true)
    private String barcode;

    // =========================================================
    // GST AND TAX CONFIGURATION
    // =========================================================

    @Size(max = 30, message = "HSN code cannot exceed 30 characters")
    @Column(name = "hsn_code", length = 30)
    private String hsnCode;

    @Size(max = 40, message = "Tax category code cannot exceed 40 characters")
    @Column(name = "tax_category_code", length = 40)
    private String taxCategoryCode;

    @PositiveOrZero(message = "GST rate cannot be negative")
    @Column(name = "gst_rate", precision = 5, scale = 2)
    private BigDecimal gstRate;

    // QuickMart uses GST-inclusive selling prices by default.
    @Column(
            name = "selling_price_includes_gst",
            nullable = false
    )
    private Boolean sellingPriceIncludesGst = true;

    // =========================================================
    // HOMEPAGE CONFIGURATION
    // =========================================================

    @Column(name = "featured", nullable = false)
    private Boolean featured = false;

    @PositiveOrZero(message = "Featured order cannot be negative")
    @Column(name = "featured_order", nullable = false)
    private Integer featuredOrder = 0;
}
