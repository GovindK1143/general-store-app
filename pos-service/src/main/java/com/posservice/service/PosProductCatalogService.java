package com.posservice.service;

import com.posservice.client.ProductServiceClient;
import com.posservice.dto.ProductCatalogResponse;
import com.posservice.security.PosUserPrincipal;
import feign.FeignException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PosProductCatalogService {
    private final ProductServiceClient productServiceClient;
    private final PosStoreContextService posStoreContextService;

    public List<ProductCatalogResponse> search(PosUserPrincipal principal, Long storeId, String keyword) {
        posStoreContextService.resolveContext(principal, storeId);
        if (keyword == null || keyword.trim().length() < 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Enter at least 2 characters to search products");
        }
        try { return productServiceClient.searchActiveProducts(keyword.trim()); }
        catch (FeignException ex) { throw mapFailure(ex); }
    }

    public ProductCatalogResponse getById(PosUserPrincipal principal, Long storeId, Long productId) {
        posStoreContextService.resolveContext(principal, storeId);
        try { return productServiceClient.getActiveProductById(productId); }
        catch (FeignException ex) { throw mapFailure(ex); }
    }

    public ProductCatalogResponse lookup(PosUserPrincipal principal, Long storeId, String code) {
        posStoreContextService.resolveContext(principal, storeId);
        if (code == null || code.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SKU or barcode is required");
        }
        try { return productServiceClient.lookupBySkuOrBarcode(code.trim()); }
        catch (FeignException ex) { throw mapFailure(ex); }
    }

    private ResponseStatusException mapFailure(FeignException ex) {
        if (ex.status() == 404) return new ResponseStatusException(HttpStatus.NOT_FOUND, "Active product was not found");
        if (ex.status() == 401 || ex.status() == 403) return new ResponseStatusException(
                HttpStatus.BAD_GATEWAY, "Product Service rejected the POS catalogue request");
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Unable to retrieve product information from Product Service");
    }
}
