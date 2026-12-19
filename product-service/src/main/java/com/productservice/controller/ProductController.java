
package com.productservice.controller;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.productservice.dto.ProductCreateRequest;
import com.productservice.dto.ProductResponse;
import com.productservice.dto.ProductUpdateRequest;
import com.productservice.dto.StockUpdateBatchRequest;
import com.productservice.mapper.ProductMapper;
import com.productservice.model.Product;
import com.productservice.service.ProductService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/products")
public class ProductController {

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductMapper productMapper;

    // =========================================================
    // ADD PRODUCT
    // =========================================================

    @PostMapping("/add")
    public ResponseEntity<ProductResponse> addProduct(
            @Valid @RequestBody ProductCreateRequest request) {

        Product product = productMapper.toEntity(request);

        Product savedProduct = productService.addProduct(product);

        return ResponseEntity.ok(
                productMapper.toResponse(savedProduct)
        );
    }

    // =========================================================
    // BULK ADD PRODUCTS - ADMIN ONLY
    // =========================================================

    @PostMapping("/add/bulk")
    public ResponseEntity<List<ProductResponse>> addProductsBulk(
            @RequestBody List<@Valid ProductCreateRequest> requests) {

        List<Product> products = requests.stream()
                .map(productMapper::toEntity)
                .toList();

        List<ProductResponse> savedProducts =
                productService.addProductsBulk(products)
                        .stream()
                        .map(productMapper::toResponse)
                        .toList();

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(savedProducts);
    }

    // =========================================================
    // GET PRODUCT BY ID
    // =========================================================

    @GetMapping("/id/{productId}")
    public ResponseEntity<ProductResponse> getProductById(
            @PathVariable Long productId) {

        return ResponseEntity.ok(
                productMapper.toResponse(
                        productService.getProductById(productId)
                )
        );
    }

    // =========================================================
    // GET ALL ACTIVE PRODUCTS
    // =========================================================

    @GetMapping("/all")
    public ResponseEntity<List<ProductResponse>> getAllProducts() {

        List<ProductResponse> products =
                productService.getAllProducts()
                        .stream()
                        .map(productMapper::toResponse)
                        .toList();

        return ResponseEntity.ok(products);
    }

    // ADMIN: GET ALL PRODUCTS INCLUDING INACTIVE
    @GetMapping("/admin/all")
    public ResponseEntity<List<ProductResponse>> getAllProductsForAdmin() {

        List<ProductResponse> products =
                productService.getAllProductsForAdmin()
                        .stream()
                        .map(productMapper::toResponse)
                        .toList();

        return ResponseEntity.ok(products);
    }

    // =========================================================
    // GET ACTIVE CATEGORIES
    // =========================================================

    @GetMapping("/categories")
    public ResponseEntity<List<String>> getActiveCategories() {

        return ResponseEntity.ok(
                productService.getActiveCategories()
        );
    }

    // =========================================================
    // GET FEATURED PRODUCTS
    // =========================================================

    @GetMapping("/featured")
    public ResponseEntity<List<ProductResponse>> getFeaturedProducts() {

        List<ProductResponse> products =
                productService.getFeaturedProducts()
                        .stream()
                        .map(productMapper::toResponse)
                        .toList();

        return ResponseEntity.ok(products);
    }

    // =========================================================
    // GET PRODUCTS BY CATEGORY
    // =========================================================

    @GetMapping("/category/{category}")
    public ResponseEntity<List<ProductResponse>> getProductsByCategory(
            @PathVariable String category) {

        List<ProductResponse> products =
                productService.getProductsByCategory(category)
                        .stream()
                        .map(productMapper::toResponse)
                        .toList();

        return ResponseEntity.ok(products);
    }

    // =========================================================
    // SEARCH PRODUCTS
    // =========================================================

    @GetMapping("/search")
    public ResponseEntity<List<ProductResponse>> searchProducts(
            @RequestParam String keyword) {

        List<ProductResponse> products =
                productService.searchProducts(keyword)
                        .stream()
                        .map(productMapper::toResponse)
                        .toList();

        return ResponseEntity.ok(products);
    }

    // =========================================================
    // LOOK UP ACTIVE PRODUCT BY SKU OR BARCODE (POS SCANNER)
    // =========================================================

    @GetMapping("/lookup")
    public ResponseEntity<ProductResponse> lookupByScanCode(
            @RequestParam("code") String code) {
        return ResponseEntity.ok(
                productMapper.toResponse(
                        productService.findActiveProductByScanCode(code)));
    }

    // =========================================================
    // UPDATE STOCK - LEGACY COMPATIBILITY
    // =========================================================

    @PostMapping("/update-stock")
    public ResponseEntity<String> updateStock(
            @RequestBody Map<String, Object> request) {

        Long productId =
                Long.valueOf(request.get("productId").toString());

        int quantity =
                Integer.parseInt(request.get("quantity").toString());

        productService.updateStock(productId, quantity);

        return ResponseEntity.ok(
                "Stock updated successfully"
        );
    }

    // =========================================================
    // UPDATE STOCK - BATCH
    // =========================================================

    @PostMapping("/update-stock/batch")
    public ResponseEntity<String> updateStockBatch(
            @Valid @RequestBody StockUpdateBatchRequest request) {

        productService.updateStockBatch(request);

        return ResponseEntity.ok(
                "Stock updated successfully for all products"
        );
    }

    // =========================================================
    // UPDATE PRODUCT
    // =========================================================

    @PutMapping("/{productId}")
    public ResponseEntity<ProductResponse> updateProduct(
            @PathVariable Long productId,
            @Valid @RequestBody ProductUpdateRequest request) {

        Product updatedProduct =
                productService.updateProduct(
                        productId,
                        productMapper.toUpdateEntity(request)
                );

        return ResponseEntity.ok(
                productMapper.toResponse(updatedProduct)
        );
    }

    // =========================================================
    // ACTIVATE / DEACTIVATE PRODUCT
    // =========================================================

    @PatchMapping("/{productId}/status")
    public ResponseEntity<ProductResponse> updateProductStatus(
            @PathVariable Long productId,
            @RequestParam Boolean active) {

        Product updatedProduct =
                productService.updateProductStatus(productId, active);

        return ResponseEntity.ok(
                productMapper.toResponse(updatedProduct)
        );
    }
}
