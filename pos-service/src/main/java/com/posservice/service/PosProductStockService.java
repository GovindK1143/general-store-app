package com.posservice.service;

import com.posservice.client.InventoryServiceClient;
import com.posservice.client.ProductServiceClient;

import com.posservice.dto.InventoryAvailabilityResponse;
import com.posservice.dto.ProductCatalogResponse;
import com.posservice.dto.PosProductStockResponse;

import com.posservice.security.PosUserPrincipal;

import feign.FeignException;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PosProductStockService {

    private final ProductServiceClient productServiceClient;

    private final InventoryServiceClient inventoryServiceClient;

    private final PosStoreContextService posStoreContextService;

    @Value("${quickmart.security.internal.inventory-service-key}")
    private String inventoryServiceKey;

    public List<PosProductStockResponse> searchProducts(
            PosUserPrincipal principal,
            Long storeId,
            String keyword) {

        posStoreContextService.resolveContext(principal, storeId);

        if (keyword == null || keyword.trim().length() < 2) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Enter at least 2 characters to search products"
            );
        }

        try {

            List<ProductCatalogResponse> products =
                    productServiceClient.searchActiveProducts(
                            keyword.trim()
                    );

            return buildStockResponses(storeId, products);

        } catch (FeignException ex) {

            throw mapProductServiceFailure(ex);
        }
    }

    public PosProductStockResponse getProductById(
            PosUserPrincipal principal,
            Long storeId,
            Long productId) {

        posStoreContextService.resolveContext(principal, storeId);

        if (productId == null || productId <= 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Valid product ID is required"
            );
        }

        try {

            ProductCatalogResponse product =
                    productServiceClient.getActiveProductById(productId);

            validateActiveProduct(product);

            return buildStockResponses(storeId, List.of(product))
                    .get(0);

        } catch (FeignException ex) {

            throw mapProductServiceFailure(ex);
        }
    }

    public PosProductStockResponse lookupProduct(
            PosUserPrincipal principal,
            Long storeId,
            String code) {

        posStoreContextService.resolveContext(principal, storeId);

        if (code == null || code.trim().isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "SKU or barcode is required"
            );
        }

        try {

            ProductCatalogResponse product =
                    productServiceClient.lookupBySkuOrBarcode(
                            code.trim()
                    );

            validateActiveProduct(product);

            return buildStockResponses(storeId, List.of(product))
                    .get(0);

        } catch (FeignException ex) {

            throw mapProductServiceFailure(ex);
        }
    }

    private List<PosProductStockResponse> buildStockResponses(
            Long storeId,
            List<ProductCatalogResponse> products) {

        if (products == null || products.isEmpty()) {
            return List.of();
        }

        List<ProductCatalogResponse> activeProducts =
                products.stream()
                        .filter(product ->
                                product != null
                                        && product.id() != null
                                        && Boolean.TRUE.equals(product.active())
                        )
                        .toList();

        if (activeProducts.isEmpty()) {
            return List.of();
        }

        List<Long> productIds =
                activeProducts.stream()
                        .map(ProductCatalogResponse::id)
                        .distinct()
                        .toList();

        List<InventoryAvailabilityResponse> inventoryResponses;

        try {

            inventoryResponses =
                    inventoryServiceClient.getProductAvailability(
                            storeId,
                            productIds,
                            inventoryServiceKey
                    );

        } catch (FeignException ex) {

            throw mapInventoryServiceFailure(ex);
        }

        Map<Long, InventoryAvailabilityResponse> inventoryByProduct =
                new HashMap<>();

        if (inventoryResponses != null) {

            inventoryByProduct =
                    inventoryResponses.stream()
                            .filter(item ->
                                    item != null && item.productId() != null
                            )
                            .collect(Collectors.toMap(
                                    InventoryAvailabilityResponse::productId,
                                    item -> item,
                                    (first, second) -> first
                            ));
        }

        List<PosProductStockResponse> result =
                new ArrayList<>();

        for (ProductCatalogResponse product : activeProducts) {

            InventoryAvailabilityResponse inventory =
                    inventoryByProduct.get(product.id());

            if (inventory == null) {

                inventory = new InventoryAvailabilityResponse(
                        storeId,
                        product.id(),
                        BigDecimal.ZERO,
                        false,
                        true
                );
            }

            result.add(
                    new PosProductStockResponse(
                            product,
                            inventory
                    )
            );
        }

        return result;
    }

    private void validateActiveProduct(
            ProductCatalogResponse product) {

        if (product == null || product.id() == null) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Product not found"
            );
        }

        if (!Boolean.TRUE.equals(product.active())) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Product is inactive or unavailable"
            );
        }
    }

    private ResponseStatusException mapProductServiceFailure(
            FeignException ex) {

        if (ex.status() == 404) {

            return new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Product not found"
            );
        }

        if (ex.status() == 401 || ex.status() == 403) {

            return new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Product Service rejected the POS request"
            );
        }

        return new ResponseStatusException(
                HttpStatus.BAD_GATEWAY,
                "Unable to retrieve product information"
        );
    }

    private ResponseStatusException mapInventoryServiceFailure(
            FeignException ex) {

        if (ex.status() == 404) {

            return new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Store not found in Inventory Service"
            );
        }

        if (ex.status() == 409) {

            return new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Inventory is unavailable for this store"
            );
        }

        if (ex.status() == 401 || ex.status() == 403) {

            return new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Inventory Service rejected POS authentication"
            );
        }

        return new ResponseStatusException(
                HttpStatus.BAD_GATEWAY,
                "Unable to retrieve store inventory"
        );
    }
}