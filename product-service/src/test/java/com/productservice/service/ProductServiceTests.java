
package com.productservice.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;

import com.productservice.model.Product;
import com.productservice.repository.ProductRepository;
import com.productservice.repository.StockUpdateTransactionRepository;

import jakarta.validation.Validator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.cache.CacheManager;

@ExtendWith(MockitoExtension.class)
class ProductServiceTests {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private StockUpdateTransactionRepository stockUpdateTransactionRepository;

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Validator validator;

    @InjectMocks
    private ProductService productService;

    private Product validProduct;

    @BeforeEach
    void setUp() {

        validProduct = new Product();

        validProduct.setName("Basmati Rice");
        validProduct.setCategory("Rice");
        validProduct.setMrp(120.00);
        validProduct.setSellingPrice(110.00);
        validProduct.setStock(10);

        validProduct.setSku("rice-001");
        validProduct.setBarcode("8901234567890");

        validProduct.setHsnCode("1006");
        validProduct.setTaxCategoryCode("GST_5");
        validProduct.setGstRate(new BigDecimal("5.00"));

        validProduct.setSellingPriceIncludesGst(true);
        validProduct.setActive(true);
        validProduct.setFeatured(false);
        validProduct.setFeaturedOrder(0);
    }

    @Test
    void shouldCreateProductWithNormalizedSku() {

        when(productRepository.existsBySkuIgnoreCase("RICE-001"))
                .thenReturn(false);

        when(productRepository.existsByBarcodeIgnoreCase("8901234567890"))
                .thenReturn(false);

        when(productRepository.save(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Product saved = productService.addProduct(validProduct);

        assertEquals("RICE-001", saved.getSku());
        assertEquals("8901234567890", saved.getBarcode());
        assertEquals(new BigDecimal("5.00"), saved.getGstRate());
        assertTrue(saved.getSellingPriceIncludesGst());

        verify(productRepository).save(validProduct);
    }

    @Test
    void shouldRejectProductWithoutSku() {

        validProduct.setSku(null);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> productService.addProduct(validProduct)
                );

        assertEquals(
                "SKU is mandatory for new products",
                exception.getMessage()
        );

        verify(productRepository, never()).save(any());
    }

    @Test
    void shouldRejectProductWithoutGstRate() {

        validProduct.setGstRate(null);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> productService.addProduct(validProduct)
                );

        assertEquals(
                "GST rate is mandatory for new products",
                exception.getMessage()
        );

        verify(productRepository, never()).save(any());
    }

    @Test
    void shouldRejectDuplicateSku() {

        when(productRepository.existsBySkuIgnoreCase("RICE-001"))
                .thenReturn(true);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> productService.addProduct(validProduct)
                );

        assertTrue(exception.getMessage().contains("SKU already exists"));

        verify(productRepository, never()).save(any());
    }

    @Test
    void shouldAllowZeroPercentGst() {

        validProduct.setGstRate(BigDecimal.ZERO);
        validProduct.setBarcode(null);

        when(productRepository.existsBySkuIgnoreCase("RICE-001"))
                .thenReturn(false);

        when(productRepository.save(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Product saved = productService.addProduct(validProduct);

        assertEquals(BigDecimal.ZERO, saved.getGstRate());
    }

    @Test
    void shouldDefaultSellingPriceIncludesGstToTrue() {

        validProduct.setSellingPriceIncludesGst(null);
        validProduct.setBarcode(null);

        when(productRepository.existsBySkuIgnoreCase("RICE-001"))
                .thenReturn(false);

        when(productRepository.save(any(Product.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Product saved = productService.addProduct(validProduct);

        assertTrue(saved.getSellingPriceIncludesGst());
    }
}
