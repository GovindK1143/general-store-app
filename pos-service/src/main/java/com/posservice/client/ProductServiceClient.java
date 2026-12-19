package com.posservice.client;

import com.posservice.dto.ProductCatalogResponse;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "PRODUCT-SERVICE", contextId = "posProductServiceClient")
public interface ProductServiceClient {
    @GetMapping("/products/search")
    List<ProductCatalogResponse> searchActiveProducts(@RequestParam("keyword") String keyword);

    @GetMapping("/products/id/{productId}")
    ProductCatalogResponse getActiveProductById(@PathVariable("productId") Long productId);

    @GetMapping("/products/lookup")
    ProductCatalogResponse lookupBySkuOrBarcode(@RequestParam("code") String code);
}
