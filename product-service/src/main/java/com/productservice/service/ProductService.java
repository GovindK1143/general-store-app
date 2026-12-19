package com.productservice.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.math.BigDecimal;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Locale;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import com.productservice.dto.StockUpdateBatchRequest;
import com.productservice.dto.StockUpdateItem;
import com.productservice.exception.InsufficientStockException;
import com.productservice.exception.ProductNotFoundException;
import com.productservice.model.Product;
import com.productservice.model.StockUpdateStatus;
import com.productservice.model.StockUpdateTransaction;
import com.productservice.repository.ProductRepository;
import com.productservice.repository.StockUpdateTransactionRepository;

@Service
public class ProductService {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private StockUpdateTransactionRepository stockUpdateTransactionRepository;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private Validator validator;

    // =========================================================
    // ADD PRODUCT
    // =========================================================

    @Caching(evict = {
            @CacheEvict(value = "productList", allEntries = true),
            @CacheEvict(value = "productCategory", allEntries = true),
            @CacheEvict(value = "productSearch", allEntries = true)
    })
    public Product addProduct(Product product) {

        if (product.getStock() == null) {
            product.setStock(0);
        }

        if (product.getActive() == null) {
            product.setActive(true);
        }

        if (product.getFeatured() == null) {
            product.setFeatured(false);
        }

        if (product.getFeaturedOrder() == null) {
            product.setFeaturedOrder(0);
        }

        if (product.getSellingPriceIncludesGst() == null) {
            product.setSellingPriceIncludesGst(true);
        }

        normalizeProductIdentifiers(product);

        validateNewProduct(product);
        validateProduct(product);
        validateUniqueIdentifiers(product);

        return productRepository.save(product);
    }

    // =========================================================
// BULK ADD PRODUCTS - ADMIN
// All rows are validated before saving any product.
// =========================================================

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "productList", allEntries = true),
            @CacheEvict(value = "productCategory", allEntries = true),
            @CacheEvict(value = "productSearch", allEntries = true)
    })
    public List<Product> addProductsBulk(List<Product> products) {

        if (products == null || products.isEmpty()) {
            throw new IllegalArgumentException(
                    "At least one product is required"
            );
        }

        if (products.size() > 500) {
            throw new IllegalArgumentException(
                    "A maximum of 500 products can be imported per request"
            );
        }

        Set<String> productKeys = new HashSet<>();
        Set<String> skuKeys = new HashSet<>();
        Set<String> barcodeKeys = new HashSet<>();

        // Validate the complete batch before calling saveAll().
        for (int index = 0; index < products.size(); index++) {

            Product product = products.get(index);
            int csvRow = index + 2; // Header is row 1.

            if (product == null) {
                throw new IllegalArgumentException(
                        "CSV row " + csvRow + ": product cannot be empty"
                );
            }

            // Always generate a new database ID.
            product.setId(null);

            if (product.getStock() == null) {
                product.setStock(0);
            }

            if (product.getActive() == null) {
                product.setActive(true);
            }

            if (product.getFeatured() == null) {
                product.setFeatured(false);
            }

            if (product.getFeaturedOrder() == null) {
                product.setFeaturedOrder(0);
            }

            normalizeProductIdentifiers(product);

            try {
                validateNewProduct(product);
                validateUniqueIdentifiers(product);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(
                        "CSV row " + csvRow + ": " + exception.getMessage(),
                        exception
                );
            }

            Set<ConstraintViolation<Product>> violations =
                    validator.validate(product);

            if (!violations.isEmpty()) {
                throw new IllegalArgumentException(
                        "CSV row " + csvRow + ": "
                                + violations.iterator().next().getMessage()
                );
            }

            try {
                validateProduct(product);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(
                        "CSV row " + csvRow + ": " + exception.getMessage(),
                        exception
                );
            }

            if (!skuKeys.add(product.getSku())) {
                throw new IllegalArgumentException(
                        "CSV row " + csvRow + ": duplicate SKU in this upload"
                );
            }

            if (product.getBarcode() != null
                    && !barcodeKeys.add(product.getBarcode())) {

                throw new IllegalArgumentException(
                        "CSV row " + csvRow + ": duplicate barcode in this upload"
                );
            }

            String duplicateKey =
                    normalizeProductKey(product.getName()) + "|" +
                            normalizeProductKey(product.getBrand()) + "|" +
                            normalizeProductKey(product.getCategory());

            if (!productKeys.add(duplicateKey)) {
                throw new IllegalArgumentException(
                        "CSV row " + csvRow
                                + ": duplicate product name, brand and category "
                                + "within this upload"
                );
            }
        }

        return productRepository.saveAll(products);
    }

    private String normalizeProductKey(String value) {
        return value == null
                ? ""
                : value.trim().toLowerCase(Locale.ROOT);
    }

    // =========================================================
    // GET ALL ACTIVE PRODUCTS
    // =========================================================

    @Cacheable(value = "productList", key = "'all'")
    public List<Product> getAllProducts() {
        return productRepository.findByActiveTrue();
    }

    // ADMIN: Return active and inactive products.
    public List<Product> getAllProductsForAdmin() {
        return productRepository.findAll();
    }

    // =========================================================
    // GET DISTINCT CATEGORIES WITH ACTIVE PRODUCTS
    // Kept uncached until RedisConfig has been reviewed.
    // =========================================================

    public List<String> getActiveCategories() {
        return productRepository.findDistinctActiveCategories();
    }

    // =========================================================
    // GET FEATURED PRODUCTS FOR QUICKMART HOMEPAGE
    // Kept uncached until RedisConfig has been reviewed.
    // =========================================================

    public List<Product> getFeaturedProducts() {
        return productRepository
                .findByActiveTrueAndFeaturedTrueOrderByFeaturedOrderAscNameAsc();
    }

    // =========================================================
    // GET PRODUCTS BY CATEGORY
    // =========================================================

    @Cacheable(value = "productCategory", key = "#category.toLowerCase()")
    public List<Product> getProductsByCategory(String category) {
        return productRepository
                .findByCategoryIgnoreCaseAndActiveTrue(category);
    }

    // =========================================================
    // SEARCH PRODUCTS
    // =========================================================

    @Cacheable(
            value = "productSearch",
            key = "#keyword.trim().toLowerCase()"
    )
    public List<Product> searchProducts(String keyword) {
        return productRepository
                .findByNameContainingIgnoreCaseAndActiveTrue(keyword);
    }

    // =========================================================
    // GET PRODUCT BY ID
    // =========================================================

    @Cacheable(value = "products", key = "#productId")
    public Product getProductById(Long productId) {

        Product product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(
                        "Product not found with ID: " + productId
                ));

        if (!Boolean.TRUE.equals(product.getActive())) {
            throw new ProductNotFoundException(
                    "Product is currently unavailable"
            );
        }

        return product;
    }

    // =========================================================
    // LOOK UP ACTIVE PRODUCT BY SKU OR BARCODE (POS SCANNER)
    // =========================================================

    public Product findActiveProductByScanCode(String code) {
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("SKU or barcode is required");
        }
        String normalizedCode = code.trim();
        return productRepository
                .findFirstByActiveTrueAndSkuIgnoreCaseOrActiveTrueAndBarcodeIgnoreCase(
                        normalizedCode, normalizedCode)
                .orElseThrow(() -> new ProductNotFoundException(
                        "No active product found for the supplied SKU or barcode"));
    }

    // =========================================================
    // UPDATE PRODUCT
    // =========================================================

    @Caching(evict = {
            @CacheEvict(value = "products", key = "#productId"),
            @CacheEvict(value = "productList", allEntries = true),
            @CacheEvict(value = "productCategory", allEntries = true),
            @CacheEvict(value = "productSearch", allEntries = true)
    })
    public Product updateProduct(Long productId, Product updatedProduct) {

        Product existingProduct = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(
                        "Product not found with ID: " + productId
                ));

        if (updatedProduct.getName() != null) {
            existingProduct.setName(updatedProduct.getName().trim());
        }

        if (updatedProduct.getBrand() != null) {
            existingProduct.setBrand(updatedProduct.getBrand().trim());
        }

        if (updatedProduct.getCategory() != null) {
            existingProduct.setCategory(updatedProduct.getCategory().trim());
        }

        if (updatedProduct.getDescription() != null) {
            existingProduct.setDescription(updatedProduct.getDescription().trim());
        }

        if (updatedProduct.getImageUrl() != null) {
            existingProduct.setImageUrl(updatedProduct.getImageUrl().trim());
        }

        if (updatedProduct.getUnit() != null) {
            existingProduct.setUnit(updatedProduct.getUnit().trim());
        }

        if (updatedProduct.getMrp() != null) {
            existingProduct.setMrp(updatedProduct.getMrp());
        }

        if (updatedProduct.getSellingPrice() != null) {
            existingProduct.setSellingPrice(updatedProduct.getSellingPrice());
        }

        if (updatedProduct.getStock() != null) {
            existingProduct.setStock(updatedProduct.getStock());
        }

        if (updatedProduct.getActive() != null) {
            existingProduct.setActive(updatedProduct.getActive());
        }

        // Wrapper types (Boolean and Integer) let us distinguish an omitted
        // field from an explicit false or zero in an update request.
        if (updatedProduct.getFeatured() != null) {
            existingProduct.setFeatured(updatedProduct.getFeatured());
        }

        if (updatedProduct.getFeaturedOrder() != null) {
            existingProduct.setFeaturedOrder(updatedProduct.getFeaturedOrder());
        }

        if (updatedProduct.getSku() != null) {
            existingProduct.setSku(updatedProduct.getSku());
        }

        if (updatedProduct.getBarcode() != null) {
            existingProduct.setBarcode(updatedProduct.getBarcode());
        }

        if (updatedProduct.getHsnCode() != null) {
            existingProduct.setHsnCode(updatedProduct.getHsnCode());
        }

        if (updatedProduct.getTaxCategoryCode() != null) {
            existingProduct.setTaxCategoryCode(
                    updatedProduct.getTaxCategoryCode()
            );
        }

        if (updatedProduct.getGstRate() != null) {
            existingProduct.setGstRate(updatedProduct.getGstRate());
        }

        if (updatedProduct.getSellingPriceIncludesGst() != null) {
            existingProduct.setSellingPriceIncludesGst(
                    updatedProduct.getSellingPriceIncludesGst()
            );
        }

        normalizeProductIdentifiers(existingProduct);

        validateGstRate(existingProduct.getGstRate());
        validateUniqueIdentifiers(existingProduct);

        validateProduct(existingProduct);

        return productRepository.save(existingProduct);
    }

    // =========================================================
    // ACTIVATE / DEACTIVATE PRODUCT
    // =========================================================

    @Caching(evict = {
            @CacheEvict(value = "products", key = "#productId"),
            @CacheEvict(value = "productList", allEntries = true),
            @CacheEvict(value = "productCategory", allEntries = true),
            @CacheEvict(value = "productSearch", allEntries = true)
    })
    public Product updateProductStatus(Long productId, Boolean active) {

        Product product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(
                        "Product not found with ID: " + productId
                ));

        if (active == null) {
            throw new IllegalArgumentException(
                    "Active status must be true or false"
            );
        }

        product.setActive(active);

        return productRepository.save(product);
    }

    // =========================================================
    // UPDATE / REDUCE STOCK
    // =========================================================

    @Caching(evict = {
            @CacheEvict(value = "products", key = "#productId"),
            @CacheEvict(value = "productList", allEntries = true),
            @CacheEvict(value = "productCategory", allEntries = true),
            @CacheEvict(value = "productSearch", allEntries = true)
    })
    public void updateStock(Long productId, int quantity) {

        Product product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(
                        "Product not found with ID: " + productId
                ));

        if (quantity <= 0) {
            throw new IllegalArgumentException(
                    "Quantity must be greater than zero"
            );
        }

        if (product.getStock() < quantity) {
            throw new InsufficientStockException(
                    "Insufficient stock. Available stock: " + product.getStock()
            );
        }

        product.setStock(product.getStock() - quantity);
        productRepository.save(product);
    }


    private void normalizeProductIdentifiers(Product product) {

        if (product.getSku() != null) {
            String sku = product.getSku().trim().toUpperCase(Locale.ROOT);

            product.setSku(sku.isEmpty() ? null : sku);
        }

        if (product.getBarcode() != null) {
            String barcode = product.getBarcode().trim();

            product.setBarcode(barcode.isEmpty() ? null : barcode);
        }

        if (product.getHsnCode() != null) {
            String hsn = product.getHsnCode().trim();

            product.setHsnCode(hsn.isEmpty() ? null : hsn);
        }

        if (product.getTaxCategoryCode() != null) {
            String taxCategory = product.getTaxCategoryCode().trim();

            product.setTaxCategoryCode(
                    taxCategory.isEmpty() ? null : taxCategory
            );
        }
    }

    private void validateNewProduct(Product product) {

        if (product.getSku() == null || product.getSku().isBlank()) {
            throw new IllegalArgumentException(
                    "SKU is mandatory for new products"
            );
        }

        if (product.getGstRate() == null) {
            throw new IllegalArgumentException(
                    "GST rate is mandatory for new products"
            );
        }

        validateGstRate(product.getGstRate());
    }

    private void validateGstRate(BigDecimal gstRate) {

        if (gstRate == null) {
            return;
        }

        if (gstRate.compareTo(BigDecimal.ZERO) < 0
                || gstRate.compareTo(new BigDecimal("100.00")) > 0) {

            throw new IllegalArgumentException(
                    "GST rate must be between 0 and 100"
            );
        }
    }

    private void validateUniqueIdentifiers(Product product) {

        String sku = product.getSku();
        String barcode = product.getBarcode();
        Long productId = product.getId();

        if (sku != null && !sku.isBlank()) {

            boolean skuExists = productId == null
                    ? productRepository.existsBySkuIgnoreCase(sku)
                    : productRepository.existsBySkuIgnoreCaseAndIdNot(
                    sku, productId
            );

            if (skuExists) {
                throw new IllegalArgumentException(
                        "SKU already exists: " + sku
                );
            }
        }

        if (barcode != null && !barcode.isBlank()) {

            boolean barcodeExists = productId == null
                    ? productRepository.existsByBarcodeIgnoreCase(barcode)
                    : productRepository.existsByBarcodeIgnoreCaseAndIdNot(
                    barcode, productId
            );

            if (barcodeExists) {
                throw new IllegalArgumentException(
                        "Barcode already exists: " + barcode
                );
            }
        }
    }

    // =========================================================
    // PRODUCT VALIDATION
    // =========================================================

    private void validateProduct(Product product) {

        if (product.getName() == null || product.getName().trim().isEmpty()) {
            throw new IllegalArgumentException("Product name is required");
        }

        if (product.getCategory() == null || product.getCategory().trim().isEmpty()) {
            throw new IllegalArgumentException("Product category is required");
        }

        if (product.getMrp() == null || product.getMrp() < 0) {
            throw new IllegalArgumentException(
                    "MRP must be greater than or equal to zero"
            );
        }

        if (product.getSellingPrice() == null || product.getSellingPrice() < 0) {
            throw new IllegalArgumentException(
                    "Selling price must be greater than or equal to zero"
            );
        }

        if (product.getSellingPrice() > product.getMrp()) {
            throw new IllegalArgumentException(
                    "Selling price cannot be greater than MRP"
            );
        }

        if (product.getStock() == null || product.getStock() < 0) {
            throw new IllegalArgumentException("Stock cannot be negative");
        }

        if (product.getActive() == null) {
            product.setActive(true);
        }

        if (product.getFeatured() == null) {
            product.setFeatured(false);
        }

        if (product.getFeaturedOrder() == null) {
            product.setFeaturedOrder(0);
        }

        if (product.getFeaturedOrder() < 0) {
            throw new IllegalArgumentException(
                    "Featured order cannot be negative"
            );
        }

        if (!Boolean.TRUE.equals(product.getSellingPriceIncludesGst())) {
            throw new IllegalArgumentException(
                    "QuickMart product selling prices must include GST"
            );
        }

        validateGstRate(product.getGstRate());
    }

    // =========================================================
    // BATCH UPDATE / REDUCE STOCK WITH IDEMPOTENCY
    // =========================================================

    @Transactional
    public void updateStockBatch(StockUpdateBatchRequest request) {

        if (request == null) {
            throw new IllegalArgumentException("Stock update request is required");
        }

        if (request.getOrderId() == null) {
            throw new IllegalArgumentException("Order ID is required for stock update");
        }

        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("At least one stock update item is required");
        }

        Long orderId = request.getOrderId();

        int claimed = stockUpdateTransactionRepository.claimOrder(
                orderId,
                LocalDateTime.now()
        );

        if (claimed == 0) {
            StockUpdateTransaction existingTransaction =
                    stockUpdateTransactionRepository
                            .findByOrderId(orderId)
                            .orElseThrow(() -> new IllegalStateException(
                                    "Stock update transaction already exists for orderId="
                                            + orderId
                            ));

            if (existingTransaction.getStatus() == StockUpdateStatus.COMPLETED) {
                return;
            }

            throw new IllegalStateException(
                    "Stock update is already being processed for orderId=" + orderId
            );
        }

        Set<Long> productIds = new HashSet<>();

        for (StockUpdateItem item : request.getItems()) {
            if (item == null) {
                throw new IllegalArgumentException("Stock update item cannot be null");
            }

            if (item.getProductId() == null) {
                throw new IllegalArgumentException("Product ID is required");
            }

            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new IllegalArgumentException(
                        "Quantity must be greater than zero for productId="
                                + item.getProductId()
                );
            }

            if (!productIds.add(item.getProductId())) {
                throw new IllegalArgumentException(
                        "Duplicate product ID in stock update: " + item.getProductId()
                );
            }
        }

        List<Product> productsToUpdate = new ArrayList<>();

        for (StockUpdateItem item : request.getItems()) {
            Product product = productRepository
                    .findById(item.getProductId())
                    .orElseThrow(() -> new ProductNotFoundException(
                            "Product not found with ID: " + item.getProductId()
                    ));

            if (!Boolean.TRUE.equals(product.getActive())) {
                throw new ProductNotFoundException(
                        "Product is currently unavailable: " + item.getProductId()
                );
            }

            if (product.getStock() < item.getQuantity()) {
                throw new InsufficientStockException(
                        "Insufficient stock for product: " + product.getName()
                                + ". Available: " + product.getStock()
                                + ", requested: " + item.getQuantity()
                );
            }

            product.setStock(product.getStock() - item.getQuantity());
            productsToUpdate.add(product);
        }

        // Persist stock changes in the same transaction as the idempotency record.
        productRepository.saveAll(productsToUpdate);

        StockUpdateTransaction transaction = stockUpdateTransactionRepository
                .findByOrderId(orderId)
                .orElseThrow(() -> new IllegalStateException(
                        "Stock transaction not found for orderId=" + orderId
                ));

        transaction.setStatus(StockUpdateStatus.COMPLETED);
        transaction.setProcessedAt(LocalDateTime.now());
        stockUpdateTransactionRepository.save(transaction);

        evictProductCaches(request.getItems());
    }

    // =========================================================
    // CACHE INVALIDATION AFTER BATCH STOCK UPDATE
    // =========================================================

    private void evictProductCaches(List<StockUpdateItem> items) {

        Cache productCache = cacheManager.getCache("products");
        if (productCache != null) {
            for (StockUpdateItem item : items) {
                productCache.evict(item.getProductId());
            }
        }

        // All products cache uses the key "all". Clear it so any additional
        // keys added to the cache later cannot leave stale catalogue data.
        Cache productListCache = cacheManager.getCache("productList");
        if (productListCache != null) {
            productListCache.clear();
        }

        Cache productCategoryCache = cacheManager.getCache("productCategory");
        if (productCategoryCache != null) {
            productCategoryCache.clear();
        }

        Cache productSearchCache = cacheManager.getCache("productSearch");
        if (productSearchCache != null) {
            productSearchCache.clear();
        }
    }
}
