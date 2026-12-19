package com.posservice.controller;

import com.posservice.dto.ProductCatalogResponse;
import com.posservice.security.PosUserPrincipal;
import com.posservice.service.PosProductCatalogService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/pos/products")
@RequiredArgsConstructor
public class PosProductController {
    private final PosProductCatalogService productCatalogService;

    @GetMapping("/search")
    public ResponseEntity<List<ProductCatalogResponse>> search(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @RequestParam Long storeId, @RequestParam String keyword) {
        return ResponseEntity.ok(productCatalogService.search(principal, storeId, keyword));
    }

    @GetMapping("/{productId}")
    public ResponseEntity<ProductCatalogResponse> getById(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @RequestParam Long storeId, @PathVariable Long productId) {
        return ResponseEntity.ok(productCatalogService.getById(principal, storeId, productId));
    }

    @GetMapping("/lookup")
    public ResponseEntity<ProductCatalogResponse> lookup(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @RequestParam Long storeId, @RequestParam String code) {
        return ResponseEntity.ok(productCatalogService.lookup(principal, storeId, code));
    }
}
