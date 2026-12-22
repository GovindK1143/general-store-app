package com.inventoryservice.service;

import com.inventoryservice.client.StoreServiceClient;
import com.inventoryservice.dto.StoreServiceResponse;
import com.inventoryservice.model.StoreInventory;
import com.inventoryservice.repository.StoreInventoryRepository;
import com.inventoryservice.dto.InventoryAvailabilityResponse;

import feign.FeignException;
import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PosInventoryAvailabilityService {

    private final StoreInventoryRepository inventoryRepository;
    private final StoreServiceClient storeServiceClient;

    @Value("${quickmart.security.internal.pos-service-key}")
    private String posServiceKey;

    @Transactional(readOnly = true)
    public List<InventoryAvailabilityResponse> getAvailability(
            Long storeId,
            List<Long> productIds) {

        validateRequest(storeId, productIds);

        verifyActiveStore(storeId);

        List<StoreInventory> storeInventory =
                inventoryRepository.findByStoreIdOrderByProductIdAsc(storeId);

        Map<Long, StoreInventory> inventoryByProductId =
                storeInventory.stream()
                        .collect(Collectors.toMap(
                                StoreInventory::getProductId,
                                Function.identity(),
                                (first, second) -> first
                        ));

        List<InventoryAvailabilityResponse> response =
                new ArrayList<>();

        for (Long productId : productIds) {

            StoreInventory inventory =
                    inventoryByProductId.get(productId);

            BigDecimal availableQuantity = BigDecimal.ZERO;
            BigDecimal lowStockThreshold = BigDecimal.ZERO;

            if (inventory != null) {

                availableQuantity = inventory.getAvailableQuantity();

                if (availableQuantity == null) {

                    BigDecimal onHand = inventory.getOnHandQuantity() == null
                            ? BigDecimal.ZERO
                            : inventory.getOnHandQuantity();

                    BigDecimal reserved = inventory.getReservedQuantity() == null
                            ? BigDecimal.ZERO
                            : inventory.getReservedQuantity();

                    availableQuantity = onHand.subtract(reserved);
                }

                if (availableQuantity.signum() < 0) {
                    availableQuantity = BigDecimal.ZERO;
                }

                lowStockThreshold =
                        inventory.getLowStockThreshold() == null
                                ? BigDecimal.ZERO
                                : inventory.getLowStockThreshold();
            }

            response.add(
                    new InventoryAvailabilityResponse(
                            storeId,
                            productId,
                            availableQuantity,
                            availableQuantity.signum() > 0,
                            availableQuantity.compareTo(lowStockThreshold) <= 0
                    )
            );
        }

        return response;
    }

    private void validateRequest(
            Long storeId,
            List<Long> productIds) {

        if (storeId == null || storeId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Valid store ID is required"
            );
        }

        if (productIds == null || productIds.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "At least one product ID is required"
            );
        }

        if (productIds.size() > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A maximum of 100 product IDs is allowed"
            );
        }

        Set<Long> uniqueIds = new HashSet<>();

        for (Long productId : productIds) {

            if (productId == null || productId <= 0) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid product ID"
                );
            }

            if (!uniqueIds.add(productId)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Duplicate product IDs are not allowed"
                );
            }
        }
    }

    private void verifyActiveStore(Long storeId) {

        try {

            StoreServiceResponse store =
                    storeServiceClient.getStoreByIdForPos(
                            storeId,
                            posServiceKey
                    );

            if (store == null
                    || store.id() == null
                    || !storeId.equals(store.id())) {

                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Store Service returned an invalid response"
                );
            }

            if (!"ACTIVE".equalsIgnoreCase(store.status())) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Inventory is unavailable for an inactive store"
                );
            }

        } catch (FeignException.NotFound ex) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Store not found"
            );

        } catch (FeignException.Unauthorized
                 | FeignException.Forbidden ex) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Store Service rejected POS authentication"
            );

        } catch (FeignException ex) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to verify store with Store Service"
            );
        }
    }
}