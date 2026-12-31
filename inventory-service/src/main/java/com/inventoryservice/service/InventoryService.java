
package com.inventoryservice.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.TreeMap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventoryservice.dto.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.inventoryservice.exception.IdempotencyConflictException;
import com.inventoryservice.model.enums.InventoryTransactionType;

import com.inventoryservice.client.ProductServiceClient;
import com.inventoryservice.client.StoreServiceClient;

import com.inventoryservice.model.InventoryTransaction;
import com.inventoryservice.model.OutboxEvent;
import com.inventoryservice.model.StoreInventory;

import com.inventoryservice.model.enums.OutboxPublishStatus;

import com.inventoryservice.repository.InventoryTransactionRepository;
import com.inventoryservice.repository.OutboxEventRepository;
import com.inventoryservice.repository.StoreInventoryRepository;

import com.inventoryservice.dto.PosStockBatchSaleRequest;
import com.inventoryservice.dto.PosStockBatchSaleResponse;
import com.inventoryservice.dto.PosStockSaleItemRequest;

import feign.FeignException;

import jakarta.persistence.EntityManager;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class InventoryService {

    private final StoreInventoryRepository inventoryRepository;

    private final InventoryTransactionRepository transactionRepository;

    private final OutboxEventRepository outboxEventRepository;

    private final StoreServiceClient storeServiceClient;

    private final ProductServiceClient productServiceClient;

    private final ObjectMapper objectMapper;

    private final EntityManager entityManager;

    @Value("${quickmart.security.internal.store-service-key}")
    private String storeServiceKey;

    @Value("${quickmart.security.internal.pos-service-key}")
    private String posServiceKey;

    public InventoryResponse adjustStock(
            Long storeId,
            Long productId,
            StockAdjustmentRequest request,
            Long actorEmployeeAccountId,
            String authorization) {

        validateAdjustmentRequest(request);

        // Check idempotency before performing external service calls.
        var existingTransaction =
                transactionRepository.findByIdempotencyKey(
                        request.idempotencyKey()
                );

        if (existingTransaction.isPresent()) {

            InventoryTransaction previous =
                    existingTransaction.get();

            boolean sameRequest =
                    previous.getStoreId().equals(storeId)
                            && previous.getProductId().equals(productId)
                            && previous.getTransactionType()
                            == request.transactionType()
                            && previous.getQuantityDelta()
                            .compareTo(request.quantityDelta()) == 0;

            if (!sameRequest) {
                throw new IdempotencyConflictException(
                        "Idempotency key was already used for a different stock operation"
                );
            }

            return getCurrentInventory(storeId, productId);
        }

        // Verify Store Service and Product Service records.
        verifyStoreForPublicAvailability(storeId);

        ProductServiceResponse product =
                verifyProduct(productId, authorization);

        if (request.transactionType()
                == InventoryTransactionType.STOCK_RECEIVED
                && !Boolean.TRUE.equals(product.active())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot receive stock for an inactive product"
            );
        }

        BigDecimal initialThreshold =
                request.lowStockThreshold() == null
                        ? BigDecimal.ZERO
                        : request.lowStockThreshold();

        if (initialThreshold.signum() < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Low stock threshold cannot be negative"
            );
        }

        // Create a zero-stock row when this store/product pair
        // does not have an inventory record yet.
        inventoryRepository.insertIfAbsent(
                storeId,
                productId,
                initialThreshold
        );

        // Lock the inventory row before calculating the new quantity.
        StoreInventory inventory =
                inventoryRepository
                        .findByStoreIdAndProductIdForUpdate(
                                storeId,
                                productId
                        )
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.INTERNAL_SERVER_ERROR,
                                        "Unable to initialize inventory record"
                                )
                        );

        BigDecimal onHandBefore =
                inventory.getOnHandQuantity();

        BigDecimal reservedBefore =
                inventory.getReservedQuantity();

        BigDecimal onHandAfter =
                onHandBefore.add(request.quantityDelta());

        // Do not allow stock to become negative or fall below
        // the quantity already reserved for customers.
        if (onHandAfter.signum() < 0) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Stock adjustment would result in negative inventory"
            );
        }

        if (onHandAfter.compareTo(reservedBefore) < 0) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot reduce stock below the reserved quantity"
            );
        }

        // Update threshold only when explicitly supplied.
        if (request.lowStockThreshold() != null) {
            inventory.setLowStockThreshold(
                    request.lowStockThreshold()
            );
        }

        inventory.setOnHandQuantity(onHandAfter);

        inventoryRepository.saveAndFlush(inventory);

        // Refresh the MySQL-generated available_quantity column.
        entityManager.refresh(inventory);

        // Create immutable inventory audit transaction.
        InventoryTransaction transaction =
                new InventoryTransaction();

        transaction.setStoreId(storeId);
        transaction.setProductId(productId);

        transaction.setTransactionType(
                request.transactionType()
        );

        transaction.setQuantityDelta(
                request.quantityDelta()
        );

        transaction.setOnHandBefore(onHandBefore);
        transaction.setOnHandAfter(onHandAfter);

        transaction.setReservedBefore(reservedBefore);
        transaction.setReservedAfter(reservedBefore);

        transaction.setReferenceType(
                request.transactionType().name()
        );

        transaction.setActorEmployeeAccountId(actorEmployeeAccountId);
        transaction.setReason(request.reason());
        transaction.setIdempotencyKey(
                request.idempotencyKey()
        );

        transactionRepository.saveAndFlush(transaction);

        // Persist an event in the same database transaction.
        createOutboxEvent(inventory, transaction);
        return toInventoryResponse(inventory);
    }

    @Transactional(readOnly = true)
    public InventoryResponse getInventoryByStoreAndProduct(
            Long storeId,
            Long productId,
            String authorization) {

        verifyStore(storeId);

        verifyProduct(
                productId,
                authorization
        );

        return getCurrentInventory(
                storeId,
                productId
        );
    }

    @Transactional(readOnly = true)
    public List<InventoryResponse> getInventoryByStore(
            Long storeId,
            String authorization) {

        verifyStore(storeId);

        List<StoreInventory> inventoryList =
                inventoryRepository
                        .findByStoreIdOrderByProductIdAsc(storeId);

        return inventoryList.stream()
                .map(this::toInventoryResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public InventoryAvailabilityResponse getAvailability(
            Long storeId,
            Long productId,
            String authorization) {

        verifyStoreForPublicAvailability(storeId);

        ProductServiceResponse product =
                verifyProduct(productId, authorization);

        if (!Boolean.TRUE.equals(product.active())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Product is inactive"
            );
        }

        var inventory =
                inventoryRepository.findByStoreIdAndProductId(
                        storeId,
                        productId
                );

        BigDecimal availableQuantity = inventory
                .map(StoreInventory::getAvailableQuantity)
                .orElse(BigDecimal.ZERO);

        BigDecimal threshold = inventory
                .map(StoreInventory::getLowStockThreshold)
                .orElse(BigDecimal.ZERO);

        return new InventoryAvailabilityResponse(
                storeId,
                productId,
                availableQuantity,
                availableQuantity.signum() > 0,
                availableQuantity.compareTo(threshold) <= 0
        );
    }


    private StoreServiceResponse verifyStoreForPublicAvailability(
            Long storeId) {

        try {
            StoreServiceResponse store =
                    storeServiceClient.getStoreByIdInternal(
                            storeId,
                            storeServiceKey
                    );

            if (store == null || store.id() == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Store Service returned an invalid response"
                );
            }

            if (!"ACTIVE".equalsIgnoreCase(store.status())) {
                throw new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Selected store is not active"
                );
            }

            if (!Boolean.TRUE.equals(
                    store.onlineFulfillmentEnabled())) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Selected store is not enabled for online fulfillment"
                );
            }

            return store;

        } catch (FeignException.NotFound exception) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Store not found: " + storeId
            );

        } catch (FeignException.Unauthorized exception) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Inventory Service authentication with Store Service failed"
            );

        } catch (FeignException.Forbidden exception) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Inventory Service is not authorized to access Store Service"
            );

        } catch (FeignException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to communicate with Store Service"
            );
        }
    }

    private void validateAdjustmentRequest(
            StockAdjustmentRequest request) {

        if (request == null
                || request.quantityDelta() == null
                || request.transactionType() == null
                || request.idempotencyKey() == null
                || request.idempotencyKey().isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid stock adjustment request"
            );
        }

        InventoryTransactionType type =
                request.transactionType();

        BigDecimal delta = request.quantityDelta();

        if (delta.signum() == 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Quantity delta cannot be zero"
            );
        }

        if (type == InventoryTransactionType.STOCK_RECEIVED
                && delta.signum() <= 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "STOCK_RECEIVED requires a positive quantity"
            );
        }

        if (type != InventoryTransactionType.STOCK_RECEIVED
                && type != InventoryTransactionType.STOCK_ADJUSTMENT) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Only STOCK_RECEIVED and STOCK_ADJUSTMENT are supported by this API"
            );
        }

        if (request.lowStockThreshold() != null
                && request.lowStockThreshold().signum() < 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Low stock threshold cannot be negative"
            );
        }
    }

    // =========================================================
    // VERIFY STORE THROUGH INTERNAL STORE SERVICE API
    // =========================================================

    private StoreServiceResponse verifyStore(Long storeId) {

        try {

            StoreServiceResponse store =
                    storeServiceClient.getStoreByIdInternal(
                            storeId,
                            storeServiceKey
                    );

            // Validate Store Service response.
            if (store == null
                    || store.id() == null
                    || !store.id().equals(storeId)) {

                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Store Service returned an invalid response"
                );
            }

            // Verify that the store is active.
            if (!"ACTIVE".equalsIgnoreCase(store.status())) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Inventory operations are not allowed "
                                + "for an inactive store"
                );
            }

            return store;

        } catch (FeignException.NotFound exception) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Store not found: " + storeId
            );

        } catch (FeignException.Unauthorized
                 | FeignException.Forbidden exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Store Service rejected Inventory Service credentials"
            );

        } catch (FeignException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to communicate with Store Service"
            );
        }
    }

    private ProductServiceResponse verifyProduct(
            Long productId,
            String authorization) {

        try {

            ProductServiceResponse product =
                    productServiceClient.getProductById(
                            productId,
                            authorization
                    );

            if (product == null || product.id() == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Product Service returned an invalid response"
                );
            }

            return product;

        } catch (FeignException.NotFound exception) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Product not found: " + productId
            );

        } catch (FeignException.Unauthorized exception) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Product Service rejected the authentication token"
            );

        } catch (FeignException.Forbidden exception) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Access denied by Product Service"
            );

        } catch (FeignException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to communicate with Product Service"
            );
        }
    }

    /**
     * POS-only stock deduction.
     * The POS Service must validate the cashier's active store assignment
     * before calling this method.
     */
    public InventoryResponse deductPosSaleStock(
            Long storeId,
            Long productId,
            com.inventoryservice.dto.PosStockSaleRequest request) {

        if (request == null || request.quantity() == null
                || request.quantity().signum() <= 0
                || request.posTransactionId() == null
                || request.actorUserId() == null
                || request.idempotencyKey() == null
                || request.idempotencyKey().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid POS stock sale request"
            );
        }

        var previousOpt = transactionRepository.findByIdempotencyKey(
                request.idempotencyKey()
        );

        if (previousOpt.isPresent()) {
            InventoryTransaction previous = previousOpt.get();

            boolean same = previous.getStoreId().equals(storeId)
                    && previous.getProductId().equals(productId)
                    && previous.getTransactionType() == InventoryTransactionType.POS_SALE
                    && previous.getQuantityDelta().compareTo(request.quantity().negate()) == 0
                    && java.util.Objects.equals(
                    previous.getReferenceId(), request.posTransactionId())
                    && java.util.Objects.equals(
                    previous.getActorUserId(), request.actorUserId());

            if (!same) {
                throw new IdempotencyConflictException(
                        "Idempotency key was already used for a different POS stock operation"
                );
            }

            return getCurrentInventory(storeId, productId);
        }

        try {
            StoreServiceResponse store =
                    storeServiceClient.getStoreByIdForPos(storeId, posServiceKey);

            if (store == null || store.id() == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Store Service returned an invalid response"
                );
            }

            if (!"ACTIVE".equalsIgnoreCase(store.status())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "POS sales are not allowed for an inactive store"
                );
            }

        } catch (FeignException.NotFound ex) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Store not found: " + storeId
            );
        } catch (FeignException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to verify store with Store Service"
            );
        }

        inventoryRepository.insertIfAbsent(
                storeId,
                productId,
                BigDecimal.ZERO
        );

        StoreInventory inventory =
                inventoryRepository.findByStoreIdAndProductIdForUpdate(
                        storeId,
                        productId
                ).orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "Unable to initialize inventory record"
                ));

        // Re-check after obtaining the row lock to prevent duplicate deductions.
        var lockedRetry = transactionRepository.findByIdempotencyKey(
                request.idempotencyKey()
        );

        if (lockedRetry.isPresent()) {
            InventoryTransaction previous = lockedRetry.get();

            boolean same = previous.getStoreId().equals(storeId)
                    && previous.getProductId().equals(productId)
                    && previous.getTransactionType() == InventoryTransactionType.POS_SALE
                    && previous.getQuantityDelta().compareTo(request.quantity().negate()) == 0
                    && java.util.Objects.equals(
                    previous.getReferenceId(), request.posTransactionId())
                    && java.util.Objects.equals(
                    previous.getActorUserId(), request.actorUserId());

            if (!same) {
                throw new IdempotencyConflictException(
                        "Idempotency key was already used for a different POS stock operation"
                );
            }

            return toInventoryResponse(inventory);
        }

        BigDecimal onHandBefore = inventory.getOnHandQuantity();
        BigDecimal reservedBefore = inventory.getReservedQuantity();
        BigDecimal availableBefore = inventory.getAvailableQuantity();

        if (availableBefore == null) {
            availableBefore = onHandBefore.subtract(reservedBefore);
        }

        if (availableBefore.compareTo(request.quantity()) < 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Insufficient available stock. Available: " + availableBefore
            );
        }

        BigDecimal delta = request.quantity().negate();
        BigDecimal onHandAfter = onHandBefore.add(delta);

        inventory.setOnHandQuantity(onHandAfter);
        inventoryRepository.saveAndFlush(inventory);
        entityManager.refresh(inventory);

        InventoryTransaction transaction = new InventoryTransaction();
        transaction.setStoreId(storeId);
        transaction.setProductId(productId);
        transaction.setTransactionType(InventoryTransactionType.POS_SALE);
        transaction.setQuantityDelta(delta);
        transaction.setOnHandBefore(onHandBefore);
        transaction.setOnHandAfter(onHandAfter);
        transaction.setReservedBefore(reservedBefore);
        transaction.setReservedAfter(reservedBefore);
        transaction.setReferenceType("POS_SALE");
        transaction.setReferenceId(request.posTransactionId());
        transaction.setActorUserId(request.actorUserId());
        transaction.setReason("POS sale " + request.posTransactionId());
        transaction.setIdempotencyKey(request.idempotencyKey());

        transactionRepository.saveAndFlush(transaction);

        createOutboxEvent(inventory, transaction);

        return toInventoryResponse(inventory);
    }

    private InventoryResponse getCurrentInventory(
            Long storeId,
            Long productId) {

        StoreInventory inventory =
                inventoryRepository
                        .findByStoreIdAndProductId(
                                storeId,
                                productId
                        )
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Inventory record not found for store "
                                                + storeId
                                                + " and product "
                                                + productId
                                )
                        );

        return toInventoryResponse(inventory);
    }

    private InventoryResponse toInventoryResponse(
            StoreInventory inventory) {

        return new InventoryResponse(
                inventory.getId(),
                inventory.getStoreId(),
                inventory.getProductId(),
                inventory.getOnHandQuantity(),
                inventory.getReservedQuantity(),
                inventory.getAvailableQuantity(),
                inventory.getLowStockThreshold(),
                inventory.getVersion(),
                inventory.getLastUpdated()
        );
    }

    private void createOutboxEvent(
            StoreInventory inventory,
            InventoryTransaction transaction) {

        String eventId = UUID.randomUUID().toString();

        Map<String, Object> payload = new LinkedHashMap<>();

        payload.put("eventId", eventId);
        payload.put("eventType", "InventoryStockChanged");
        payload.put("storeId", inventory.getStoreId());
        payload.put("productId", inventory.getProductId());
        payload.put("transactionId", transaction.getId());
        payload.put("transactionType", transaction.getTransactionType().name());
        payload.put("quantityDelta", transaction.getQuantityDelta());
        payload.put("referenceType", transaction.getReferenceType());
        payload.put("referenceId", transaction.getReferenceId());
        payload.put("onHandQuantity", inventory.getOnHandQuantity());
        payload.put("reservedQuantity", inventory.getReservedQuantity());
        payload.put("availableQuantity", inventory.getAvailableQuantity());
        payload.put("occurredAt", LocalDateTime.now());

        OutboxEvent event = new OutboxEvent();

        event.setEventId(eventId);
        event.setAggregateType("STORE_INVENTORY");
        event.setAggregateId(inventory.getId());
        event.setEventType("InventoryStockChanged");
        event.setPayload(objectMapper.valueToTree(payload));
        event.setPublishStatus(OutboxPublishStatus.PENDING);
        event.setRetryCount(0);

        outboxEventRepository.save(event);
    }

    public PosStockBatchSaleResponse deductPosSaleStockBatch(
            Long storeId,
            Long posTransactionId,
            String idempotencyKey,
            PosStockBatchSaleRequest request) {

        if (storeId == null || storeId <= 0
                || posTransactionId == null || posTransactionId <= 0
                || idempotencyKey == null
                || idempotencyKey.isBlank()
                || idempotencyKey.length() > 120
                || request == null
                || request.employeeAccountId() == null
                || request.items() == null
                || request.items().isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid POS batch stock deduction request"
            );
        }

        Map<Long, BigDecimal> quantities = new java.util.TreeMap<>();

        for (PosStockSaleItemRequest item : request.items()) {

            if (item.productId() == null
                    || item.productId() <= 0
                    || item.quantity() == null
                    || item.quantity().signum() <= 0) {

                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid POS sale item"
                );
            }

            quantities.merge(
                    item.productId(),
                    item.quantity(),
                    BigDecimal::add
            );
        }

        if (quantities.size() != request.items().size()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Duplicate product IDs must be combined before deduction"
            );
        }

        // Verify idempotency before calling Store Service.
        Map<Long, InventoryTransaction> previousTransactions =
                new LinkedHashMap<>();

        boolean anyExisting = false;
        boolean allExisting = true;

        for (Map.Entry<Long, BigDecimal> entry : quantities.entrySet()) {

            String itemKey = idempotencyKey + ":" + entry.getKey();

            var previous =
                    transactionRepository.findByIdempotencyKey(itemKey);

            if (previous.isPresent()) {

                anyExisting = true;

                InventoryTransaction transaction = previous.get();

                boolean same =
                        storeId.equals(transaction.getStoreId())
                                && entry.getKey().equals(transaction.getProductId())
                                && transaction.getTransactionType()
                                == InventoryTransactionType.POS_SALE
                                && transaction.getQuantityDelta()
                                .compareTo(entry.getValue().negate()) == 0
                                && posTransactionId.equals(transaction.getReferenceId())
                                && request.employeeAccountId().equals(
                                transaction.getActorEmployeeAccountId());

                if (!same) {
                    throw new IdempotencyConflictException(
                            "POS idempotency key was reused for a different sale"
                    );
                }

                previousTransactions.put(entry.getKey(), transaction);

            } else {
                allExisting = false;
            }
        }

        if (anyExisting && !allExisting) {
            throw new IdempotencyConflictException(
                    "Partial POS inventory deduction detected; manual reconciliation required"
            );
        }

        if (allExisting) {

            List<InventoryResponse> existingInventory =
                    quantities.keySet().stream()
                            .map(productId -> getCurrentInventory(
                                    storeId,
                                    productId
                            ))
                            .toList();

            return new PosStockBatchSaleResponse(
                    storeId,
                    posTransactionId,
                    "ALREADY_DEDUCTED",
                    existingInventory
            );
        }

        // Verify active store using the dedicated POS service key.
        try {

            StoreServiceResponse store =
                    storeServiceClient.getStoreByIdForPos(
                            storeId,
                            posServiceKey
                    );

            if (store == null
                    || store.id() == null
                    || !storeId.equals(store.id())
                    || !"ACTIVE".equalsIgnoreCase(store.status())) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "POS sales are not allowed for this store"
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

        // Initialize missing rows in deterministic product-ID order.
        for (Long productId : quantities.keySet()) {
            inventoryRepository.insertIfAbsent(
                    storeId,
                    productId,
                    BigDecimal.ZERO
            );
        }

        // Lock every inventory row in product-ID order.
        List<StoreInventory> lockedInventory =
                inventoryRepository.findAllByStoreIdAndProductIdsForUpdate(
                        storeId,
                        quantities.keySet()
                );

        if (lockedInventory.size() != quantities.size()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Unable to lock all inventory records"
            );
        }

        Map<Long, StoreInventory> inventoryByProduct =
                lockedInventory.stream().collect(
                        java.util.stream.Collectors.toMap(
                                StoreInventory::getProductId,
                                inventory -> inventory
                        )
                );

        // Validate every item before changing any stock.
        for (Map.Entry<Long, BigDecimal> entry : quantities.entrySet()) {

            StoreInventory inventory =
                    inventoryByProduct.get(entry.getKey());

            BigDecimal available =
                    inventory.getOnHandQuantity()
                            .subtract(inventory.getReservedQuantity());

            if (available.compareTo(entry.getValue()) < 0) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Insufficient stock for product "
                                + entry.getKey()
                                + ". Available: "
                                + available
                );
            }
        }

        List<InventoryResponse> results = new java.util.ArrayList<>();

        // All records are locked and validated.
        // Any exception below rolls back the entire transaction.
        for (Map.Entry<Long, BigDecimal> entry : quantities.entrySet()) {

            Long productId = entry.getKey();
            BigDecimal quantity = entry.getValue();

            StoreInventory inventory =
                    inventoryByProduct.get(productId);

            BigDecimal onHandBefore =
                    inventory.getOnHandQuantity();

            BigDecimal reservedBefore =
                    inventory.getReservedQuantity();

            BigDecimal onHandAfter =
                    onHandBefore.subtract(quantity);

            inventory.setOnHandQuantity(onHandAfter);

            inventoryRepository.saveAndFlush(inventory);

            entityManager.refresh(inventory);

            InventoryTransaction transaction =
                    new InventoryTransaction();

            transaction.setStoreId(storeId);
            transaction.setProductId(productId);
            transaction.setTransactionType(
                    InventoryTransactionType.POS_SALE
            );
            transaction.setQuantityDelta(quantity.negate());
            transaction.setOnHandBefore(onHandBefore);
            transaction.setOnHandAfter(onHandAfter);
            transaction.setReservedBefore(reservedBefore);
            transaction.setReservedAfter(reservedBefore);
            transaction.setReferenceType("POS_SALE");
            transaction.setReferenceId(posTransactionId);

            transaction.setActorEmployeeAccountId(
                    request.employeeAccountId()
            );

            transaction.setReason(
                    "POS sale " + posTransactionId
            );

            transaction.setIdempotencyKey(
                    idempotencyKey + ":" + productId
            );

            transactionRepository.saveAndFlush(transaction);

            createOutboxEvent(inventory, transaction);

            results.add(toInventoryResponse(inventory));
        }

        return new PosStockBatchSaleResponse(
                storeId,
                posTransactionId,
                "DEDUCTED",
                results
        );
    }
}
