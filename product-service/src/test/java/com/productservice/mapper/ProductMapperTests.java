
package com.productservice.mapper;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;

import com.productservice.dto.ProductCreateRequest;
import com.productservice.dto.ProductResponse;
import com.productservice.model.Product;

import org.junit.jupiter.api.Test;

class ProductMapperTests {

    private final ProductMapper mapper = new ProductMapper();

    @Test
    void shouldMapCreateRequestToProduct() {

        ProductCreateRequest request = new ProductCreateRequest();

        request.setName("Basmati Rice");
        request.setCategory("Rice");
        request.setMrp(120.00);
        request.setSellingPrice(110.00);
        request.setSku("RICE-001");
        request.setGstRate(new BigDecimal("5.00"));
        request.setSellingPriceIncludesGst(true);

        Product product = mapper.toEntity(request);

        assertEquals("Basmati Rice", product.getName());
        assertEquals("RICE-001", product.getSku());
        assertEquals(new BigDecimal("5.00"), product.getGstRate());
        assertTrue(product.getSellingPriceIncludesGst());
    }

    @Test
    void shouldMapProductToResponse() {

        Product product = new Product();

        product.setId(101L);
        product.setName("Basmati Rice");
        product.setCategory("Rice");
        product.setSku("RICE-001");
        product.setGstRate(new BigDecimal("5.00"));
        product.setSellingPriceIncludesGst(true);

        ProductResponse response = mapper.toResponse(product);

        assertEquals(101L, response.getId());
        assertEquals("Basmati Rice", response.getName());
        assertEquals("RICE-001", response.getSku());
        assertEquals(new BigDecimal("5.00"), response.getGstRate());
    }
}
