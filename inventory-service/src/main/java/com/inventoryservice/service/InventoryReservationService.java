package com.inventoryservice.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;

import com.inventoryservice.client.ProductServiceClient;
import com.inventoryservice.client.StoreServiceClient;

import com.inventoryservice.dto.InventoryReservationItemRequest;
import com.inventoryservice.dto.InventoryReservationRequest;
import com.inventoryservice.dto.InventoryReservationResponse;
import com.inventoryservice.dto.ProductServiceResponse;
import com.inventoryservice.dto.StoreServiceResponse;

import com.inventoryservice.exception.IdempotencyConflictException;
import com.inventoryservice.exception.InsufficientStockException;
import com.inventoryservice.exception.InventoryNotFoundException;
import com.inventoryservice.exception.ReservationConflictException;

import com.inventoryservice.model.InventoryReservation;
import com.inventoryservice.model.InventoryReservationItem;
import com.inventoryservice.model.InventoryTransaction;
import com.inventoryservice.model.OutboxEvent;
import com.inventoryservice.model.StoreInventory;

import com.inventoryservice.model.enums.BusinessReferenceType;
import com.inventoryservice.model.enums.InventoryTransactionType;
import com.inventoryservice.model.enums.OutboxPublishStatus;
import com.inventoryservice.model.enums.ReservationStatus;

import com.inventoryservice.repository.InventoryReservationItemRepository;
import com.inventoryservice.repository.InventoryReservationRepository;
import com.inventoryservice.repository.InventoryTransactionRepository;
import com.inventoryservice.repository.OutboxEventRepository;
import com.inventoryservice.repository.StoreInventoryRepository;

import feign.FeignException;

import jakarta.persistence.EntityManager;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.annotation.Value;

@Service
@RequiredArgsConstructor
public class InventoryReservationService {

    private static final int RESERVATION_EXPIRY_MINUTES = 10;

    private final InventoryReservationRepository reservationRepository;

    private final InventoryReservationItemRepository reservationItemRepository;

    private final StoreInventoryRepository inventoryRepository;

    private final InventoryTransactionRepository transactionRepository;

    private final OutboxEventRepository outboxEventRepository;

    private final StoreServiceClient storeServiceClient;

    private final ProductServiceClient productServiceClient;

    private final ObjectMapper objectMapper;

    private final EntityManager entityManager;

    @Value("${quickmart.security.internal.store-service-key}")
    private String storeServiceKey;


    // =========================================================
    // CREATE RESERVATION
    // =========================================================

    @Transactional
    public InventoryReservationResponse createReservation(
            InventoryReservationRequest request,
            Long actorEmployeeAccountId,
            String authorization) {

        // Preserve the existing ADMIN/JWT-based reservation API.
        return createReservationInternal(
                request,
                actorEmployeeAccountId,
                authorization,
                false
        );
    }


    // =========================================================
    // RENEW / REACTIVATE ONLINE ORDER RESERVATION
    // =========================================================

    @Transactional
    public InventoryReservationResponse renewOnlineOrderReservation(
            Long reservationId) {

        if (reservationId == null || reservationId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A valid reservation ID is required"
            );
        }

        // Lock the reservation to serialize renewal and expiry.
        InventoryReservation reservation =
                reservationRepository.findByIdForUpdate(reservationId)
                        .orElseThrow(() ->
                                new InventoryNotFoundException(
                                        "Reservation not found: " + reservationId
                                )
                        );

        // This operation is exclusively for online orders.
        if (reservation.getBusinessReferenceType()
                != BusinessReferenceType.ONLINE_ORDER) {

            throw new ReservationConflictException(
                    "Only ONLINE_ORDER reservations can be renewed"
            );
        }

        // Never renew or reactivate a completed reservation.
        if (reservation.getStatus() == ReservationStatus.COMMITTED) {
            return toResponse(reservation);
        }

        // A manually released reservation must not be reactivated.
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            throw new ReservationConflictException(
                    "A manually released reservation cannot be reactivated"
            );
        }

        if (reservation.getStatus() != ReservationStatus.RESERVED
                && reservation.getStatus() != ReservationStatus.EXPIRED) {

            throw new ReservationConflictException(
                    "Unsupported reservation status: "
                            + reservation.getStatus()
            );
        }

        // Confirm that the store remains active and supports online orders.
        StoreServiceResponse store =
                verifyStore(reservation.getStoreId());

        if (!Boolean.TRUE.equals(store.onlineFulfillmentEnabled())) {
            throw new ReservationConflictException(
                    "Online fulfillment is disabled for this store"
            );
        }

        LocalDateTime now = applicationNow();

        // Load the original reservation items.
        List<InventoryReservationItem> items =
                reservationItemRepository
                        .findByReservation_IdOrderByProductIdAsc(
                                reservationId
                        );

        if (items == null || items.isEmpty()) {
            throw new ReservationConflictException(
                    "Reservation has no items"
            );
        }

        // Verify that all products are still active.
        for (InventoryReservationItem item : items) {

            verifyProduct(
                    item.getProductId(),
                    null,
                    true
            );
        }

        // ---------------------------------------------------------
        // CASE 1: RESERVATION IS STILL RESERVED
        // ---------------------------------------------------------

        if (reservation.getStatus() == ReservationStatus.RESERVED) {

            /*
             * The expiry scheduler might have selected this reservation
             * before this method acquired its lock.
             *
             * Stock is still reserved because the scheduler has not
             * successfully expired the reservation.
             *
             * Extend its expiry without changing stock quantities.
             */

            reservation.setExpiresAt(
                    now.plusMinutes(RESERVATION_EXPIRY_MINUTES)
            );

            reservationRepository.saveAndFlush(reservation);

            return toResponse(reservation);
        }

        // ---------------------------------------------------------
        // CASE 2: RESERVATION HAS ALREADY EXPIRED
        // ---------------------------------------------------------

        Map<Long, InventoryReservationItem> itemMap =
                new LinkedHashMap<>();

        for (InventoryReservationItem item : items) {
            itemMap.put(item.getProductId(), item);
        }

        List<Long> productIds = items.stream()
                .map(InventoryReservationItem::getProductId)
                .toList();

        // Lock inventory rows in the original store.
        List<StoreInventory> stockRows =
                lockReservationInventory(
                        reservation,
                        productIds
                );

        /*
         * First validate ALL products.
         * Do not modify any stock until every product is available.
         */

        for (StoreInventory stock : stockRows) {

            InventoryReservationItem item =
                    itemMap.get(stock.getProductId());

            if (item == null) {
                throw new ReservationConflictException(
                        "Reservation item is missing for product: "
                                + stock.getProductId()
                );
            }

            BigDecimal availableQuantity =
                    stock.getOnHandQuantity()
                            .subtract(stock.getReservedQuantity());

            if (availableQuantity.compareTo(item.getQuantity()) < 0) {

                throw new InsufficientStockException(
                        "Insufficient stock to reactivate reservation. "
                                + "Product ID: " + stock.getProductId()
                                + ", Available: " + availableQuantity
                                + ", Required: " + item.getQuantity()
                );
            }
        }

        // ---------------------------------------------------------
        // RESTORE RESERVED QUANTITIES
        // ---------------------------------------------------------

        Map<Long, StockSnapshot> snapshots =
                new LinkedHashMap<>();

        for (StoreInventory stock : stockRows) {

            InventoryReservationItem item =
                    itemMap.get(stock.getProductId());

            BigDecimal quantity = item.getQuantity();

            BigDecimal onHandBefore =
                    stock.getOnHandQuantity();

            BigDecimal reservedBefore =
                    stock.getReservedQuantity();

            snapshots.put(
                    stock.getProductId(),
                    new StockSnapshot(
                            stock,
                            onHandBefore,
                            reservedBefore,
                            quantity
                    )
            );

            stock.setReservedQuantity(
                    reservedBefore.add(quantity)
            );
        }

        inventoryRepository.saveAllAndFlush(stockRows);

        // Refresh generated available_quantity.
        for (StoreInventory stock : stockRows) {
            entityManager.refresh(stock);
        }

        // ---------------------------------------------------------
        // UPDATE RESERVATION HEADER
        // ---------------------------------------------------------

        reservation.setStatus(ReservationStatus.RESERVED);

        reservation.setExpiresAt(
                now.plusMinutes(RESERVATION_EXPIRY_MINUTES)
        );

        reservation.setReleasedAt(null);

        reservationRepository.saveAndFlush(reservation);

        // ---------------------------------------------------------
        // CREATE REACTIVATION AUDIT TRANSACTIONS
        // ---------------------------------------------------------

        for (StockSnapshot snapshot : snapshots.values()) {

            InventoryTransaction transaction =
                    createTransaction(
                            reservation,
                            snapshot,
                            InventoryTransactionType.RESERVATION_REACTIVATED,
                            snapshot.quantity(),
                            null,
                            "Expired online order reservation reactivated"
                    );

            /*
             * Each reactivation gets a unique audit key.
             * A subsequent reactivation after another expiry must
             * also be able to create its own audit transaction.
             */

            transaction.setIdempotencyKey(
                    "RES-REACTIVATE-"
                            + reservationId
                            + "-"
                            + snapshot.stock().getProductId()
                            + "-"
                            + UUID.randomUUID()
            );

            transactionRepository.save(transaction);
        }

        // ---------------------------------------------------------
        // PUBLISH OUTBOX EVENT
        // ---------------------------------------------------------

        createReservationOutboxEvent(
                reservation,
                "InventoryReservationReactivated",
                snapshots
        );

        return toResponse(reservation);
    }


    // =========================================================
    // INTERNAL ONLINE ORDER RESERVATION
    // =========================================================

    @Transactional
    public InventoryReservationResponse createOnlineOrderReservation(
            InventoryReservationRequest request) {

        if (request == null
                || request.businessReferenceType()
                != BusinessReferenceType.ONLINE_ORDER) {

            throw new ReservationConflictException(
                    "Order Service can create only ONLINE_ORDER reservations"
            );
        }

        return createReservationInternal(
                request,
                null,
                null,
                true
        );
    }

    // =========================================================
    // SHARED RESERVATION IMPLEMENTATION
    // =========================================================

    private InventoryReservationResponse createReservationInternal(
            InventoryReservationRequest request,
            Long actorEmployeeAccountId,
            String authorization,
            boolean internalCall) {

        Map<Long, BigDecimal> requestedItems =
                validateAndNormalizeItems(request);

        String idempotencyKey =
                request.idempotencyKey().trim();

        // Check whether this request was already processed.
        var existingByKey =
                reservationRepository.findByIdempotencyKey(
                        idempotencyKey
                );

        if (existingByKey.isPresent()) {

            return handleIdempotencyReplay(
                    existingByKey.get(),
                    request,
                    requestedItems
            );
        }

        // One business reference must have only one reservation.
        var existingByReference =
                reservationRepository
                        .findByBusinessReferenceTypeAndBusinessReferenceId(
                                request.businessReferenceType(),
                                request.businessReferenceId()
                        );

        if (existingByReference.isPresent()) {

            throw new ReservationConflictException(
                    "A reservation already exists for this business reference"
            );
        }

        // Inventory Service authenticates the caller.
        // Store Service authenticates Inventory Service.

        StoreServiceResponse store =
                verifyStore(request.storeId());

        // Online orders must use stores enabled for online fulfillment.
        if (request.businessReferenceType()
                == BusinessReferenceType.ONLINE_ORDER
                && !Boolean.TRUE.equals(
                store.onlineFulfillmentEnabled()
        )) {

            throw new ReservationConflictException(
                    "Online fulfillment is disabled for this store"
            );
        }

        // Verify every product before locking inventory.
        for (Long productId : requestedItems.keySet()) {

            verifyProduct(
                    productId,
                    authorization,
                    internalCall
            );
        }

        List<Long> productIds =
                new ArrayList<>(requestedItems.keySet());

        // Lock all inventory rows in product ID order.
        List<StoreInventory> stockRows =
                inventoryRepository
                        .findAllByStoreIdAndProductIdsForUpdate(
                                request.storeId(),
                                productIds
                        );

        if (stockRows.size() != productIds.size()) {

            for (Long productId : productIds) {

                boolean found = stockRows.stream()
                        .anyMatch(stock ->
                                stock.getProductId().equals(productId)
                        );

                if (!found) {

                    throw new InventoryNotFoundException(
                            "Inventory record not found for store "
                                    + request.storeId()
                                    + " and product "
                                    + productId
                    );
                }
            }
        }

        /*
         * Repeat duplicate checks after acquiring stock locks.
         * This protects concurrent requests for the same reference
         * that were waiting for the same inventory rows.
         */
        var replayAfterLock =
                reservationRepository.findByIdempotencyKey(
                        idempotencyKey
                );

        if (replayAfterLock.isPresent()) {

            return handleIdempotencyReplay(
                    replayAfterLock.get(),
                    request,
                    requestedItems
            );
        }

        if (reservationRepository
                .existsByBusinessReferenceTypeAndBusinessReferenceId(
                        request.businessReferenceType(),
                        request.businessReferenceId()
                )) {

            throw new ReservationConflictException(
                    "A reservation already exists for this business reference"
            );
        }

        // Verify that all requested stock is available.
        for (StoreInventory stock : stockRows) {

            BigDecimal requestedQuantity =
                    requestedItems.get(stock.getProductId());

            BigDecimal availableQuantity =
                    stock.getOnHandQuantity()
                            .subtract(stock.getReservedQuantity());

            if (availableQuantity.compareTo(requestedQuantity) < 0) {

                throw new InsufficientStockException(
                        "Insufficient stock for product "
                                + stock.getProductId()
                                + ". Available: "
                                + availableQuantity
                                + ", requested: "
                                + requestedQuantity
                );
            }
        }

        // Create reservation header.
        InventoryReservation reservation =
                new InventoryReservation();

        reservation.setBusinessReferenceType(
                request.businessReferenceType()
        );

        reservation.setBusinessReferenceId(
                request.businessReferenceId()
        );

        reservation.setStoreId(request.storeId());

        reservation.setStatus(ReservationStatus.RESERVED);

        reservation.setIdempotencyKey(idempotencyKey);

        reservation.setExpiresAt(null);

        // Add all reservation items.
        for (Map.Entry<Long, BigDecimal> entry :
                requestedItems.entrySet()) {

            InventoryReservationItem item =
                    new InventoryReservationItem();

            item.setProductId(entry.getKey());
            item.setQuantity(entry.getValue());

            reservation.addItem(item);
        }

        // Save reservation header and items first.
        reservationRepository.saveAndFlush(reservation);

        // Set expiry exactly 10 minutes after persisted creation time.
        reservation.setExpiresAt(
                reservation.getCreatedAt()
                        .plusMinutes(RESERVATION_EXPIRY_MINUTES)
        );

        reservationRepository.saveAndFlush(reservation);

        // Increase reserved stock for all products.
        Map<Long, StockSnapshot> snapshots =
                new LinkedHashMap<>();

        for (StoreInventory stock : stockRows) {

            BigDecimal quantity =
                    requestedItems.get(stock.getProductId());

            BigDecimal onHandBefore =
                    stock.getOnHandQuantity();

            BigDecimal reservedBefore =
                    stock.getReservedQuantity();

            snapshots.put(
                    stock.getProductId(),
                    new StockSnapshot(
                            stock,
                            onHandBefore,
                            reservedBefore,
                            quantity
                    )
            );

            stock.setReservedQuantity(
                    reservedBefore.add(quantity)
            );
        }

        inventoryRepository.saveAllAndFlush(stockRows);

        // Refresh generated available_quantity from MySQL.
        for (StoreInventory stock : stockRows) {

            entityManager.refresh(stock);
        }

        // Create stock reservation audit records.
        for (StockSnapshot snapshot : snapshots.values()) {

            InventoryTransaction transaction =
                    new InventoryTransaction();

            transaction.setStoreId(
                    snapshot.stock().getStoreId()
            );

            transaction.setProductId(
                    snapshot.stock().getProductId()
            );

            transaction.setTransactionType(
                    InventoryTransactionType.RESERVATION_CREATED
            );

            transaction.setQuantityDelta(
                    snapshot.quantity()
            );

            transaction.setOnHandBefore(
                    snapshot.onHandBefore()
            );

            transaction.setOnHandAfter(
                    snapshot.onHandBefore()
            );

            transaction.setReservedBefore(
                    snapshot.reservedBefore()
            );

            transaction.setReservedAfter(
                    snapshot.stock().getReservedQuantity()
            );

            transaction.setReferenceType(
                    reservation.getBusinessReferenceType().name()
            );

            transaction.setReferenceId(
                    reservation.getBusinessReferenceId()
            );

            transaction.setActorEmployeeAccountId(actorEmployeeAccountId);

            transaction.setReason(
                    "Stock reserved for "
                            + reservation.getBusinessReferenceType()
                            + " "
                            + reservation.getBusinessReferenceId()
            );

            transaction.setIdempotencyKey(
                    "RESERVE-"
                            + reservation.getId()
                            + "-"
                            + snapshot.stock().getProductId()
            );

            transactionRepository.save(transaction);
        }

        createReservationOutboxEvent(
                reservation,
                "InventoryReservationCreated",
                snapshots
        );

        return toResponse(reservation);
    }


    // =========================================================
    // GET RESERVATION
    // =========================================================

    @Transactional(readOnly = true)
    public InventoryReservationResponse getReservation(
            Long reservationId) {

        InventoryReservation reservation =
                reservationRepository.findById(reservationId)
                        .orElseThrow(() ->
                                new InventoryNotFoundException(
                                        "Reservation not found: "
                                                + reservationId
                                )
                        );

        return toResponse(reservation);
    }


    // =========================================================
    // COMMIT RESERVATION
    // =========================================================

    @Transactional
    public InventoryReservationResponse commitReservation(
            Long reservationId,
            Long actorEmployeeAccountId) {

        InventoryReservation reservation =
                reservationRepository.findByIdForUpdate(
                        reservationId
                ).orElseThrow(() ->
                        new InventoryNotFoundException(
                                "Reservation not found: " + reservationId
                        )
                );

        if (reservation.getStatus() == ReservationStatus.COMMITTED) {
            return toResponse(reservation);
        }

        if (reservation.getStatus() != ReservationStatus.RESERVED) {

            throw new ReservationConflictException(
                    "Only RESERVED reservations can be committed. Current status: "
                            + reservation.getStatus()
            );
        }

        LocalDateTime now = applicationNow();

        // An expired reservation must release its stock, not commit it.
        if (reservation.getExpiresAt() != null
                && !reservation.getExpiresAt().isAfter(now)) {

            releaseLockedReservation(
                    reservation,
                    ReservationStatus.EXPIRED,
                    actorEmployeeAccountId,
                    now
            );

            return toResponse(reservation);
        }

        List<InventoryReservationItem> items =
                reservationItemRepository
                        .findByReservation_IdOrderByProductIdAsc(
                                reservationId
                        );

        List<Long> productIds = items.stream()
                .map(InventoryReservationItem::getProductId)
                .toList();

        List<StoreInventory> stockRows =
                lockReservationInventory(
                        reservation,
                        productIds
                );

        Map<Long, InventoryReservationItem> itemMap =
                new LinkedHashMap<>();

        for (InventoryReservationItem item : items) {
            itemMap.put(item.getProductId(), item);
        }

        Map<Long, StockSnapshot> snapshots =
                new LinkedHashMap<>();

        InventoryTransactionType saleType =
                reservation.getBusinessReferenceType()
                        == BusinessReferenceType.ONLINE_ORDER
                        ? InventoryTransactionType.ONLINE_SALE
                        : InventoryTransactionType.POS_SALE;

        // Deduct both on-hand and reserved quantities.
        for (StoreInventory stock : stockRows) {

            InventoryReservationItem item =
                    itemMap.get(stock.getProductId());

            BigDecimal quantity = item.getQuantity();

            BigDecimal onHandBefore =
                    stock.getOnHandQuantity();

            BigDecimal reservedBefore =
                    stock.getReservedQuantity();

            if (reservedBefore.compareTo(quantity) < 0
                    || onHandBefore.compareTo(quantity) < 0) {

                throw new ReservationConflictException(
                        "Inventory quantities are inconsistent for product "
                                + stock.getProductId()
                );
            }

            snapshots.put(
                    stock.getProductId(),
                    new StockSnapshot(
                            stock,
                            onHandBefore,
                            reservedBefore,
                            quantity
                    )
            );

            stock.setOnHandQuantity(
                    onHandBefore.subtract(quantity)
            );

            stock.setReservedQuantity(
                    reservedBefore.subtract(quantity)
            );
        }

        inventoryRepository.saveAllAndFlush(stockRows);

        for (StoreInventory stock : stockRows) {
            entityManager.refresh(stock);
        }

        // Audit each completed sale.
        for (StockSnapshot snapshot : snapshots.values()) {

            InventoryTransaction transaction =
                    createTransaction(
                            reservation,
                            snapshot,
                            saleType,
                            snapshot.quantity().negate(),
                            actorEmployeeAccountId,
                            "Reservation committed"
                    );

            transaction.setIdempotencyKey(
                    "RES-COMMIT-"
                            + reservationId
                            + "-"
                            + snapshot.stock().getProductId()
            );

            transactionRepository.save(transaction);
        }

        reservation.setStatus(ReservationStatus.COMMITTED);
        reservation.setCommittedAt(now);

        reservationRepository.saveAndFlush(reservation);

        createReservationOutboxEvent(
                reservation,
                "InventoryReservationCommitted",
                snapshots
        );

        return toResponse(reservation);
    }


    // =========================================================
    // INTERNAL ONLINE ORDER COMMIT
    // =========================================================

    @Transactional
    public InventoryReservationResponse commitOnlineOrderReservation(
            Long reservationId) {

        InventoryReservation reservation =
                reservationRepository.findByIdForUpdate(reservationId)
                        .orElseThrow(() ->
                                new InventoryNotFoundException(
                                        "Reservation not found: " + reservationId
                                )
                        );

        if (reservation.getBusinessReferenceType()
                != BusinessReferenceType.ONLINE_ORDER) {

            throw new ReservationConflictException(
                    "Order Service can commit only ONLINE_ORDER reservations"
            );
        }

        // Reuse the existing commit logic and its stock/audit operations.
        return commitReservation(reservationId, null);
    }


    // =========================================================
    // RELEASE RESERVATION
    // =========================================================


    @Transactional
    public InventoryReservationResponse releaseReservation(
            Long reservationId,
            Long actorEmployeeAccountId) {

        InventoryReservation reservation =
                reservationRepository.findByIdForUpdate(
                        reservationId
                ).orElseThrow(() ->
                        new InventoryNotFoundException(
                                "Reservation not found: " + reservationId
                        )
                );

        if (reservation.getStatus() == ReservationStatus.RELEASED
                || reservation.getStatus() == ReservationStatus.EXPIRED) {

            return toResponse(reservation);
        }

        if (reservation.getStatus() != ReservationStatus.RESERVED) {

            throw new ReservationConflictException(
                    "A committed reservation cannot be released"
            );
        }

        releaseLockedReservation(
                reservation,
                ReservationStatus.RELEASED,
                actorEmployeeAccountId,
                applicationNow()
        );

        return toResponse(reservation);
    }


    // =========================================================
    // INTERNAL ONLINE ORDER RELEASE
    // =========================================================

    @Transactional
    public InventoryReservationResponse releaseOnlineOrderReservation(
            Long reservationId) {

        InventoryReservation reservation =
                reservationRepository.findByIdForUpdate(reservationId)
                        .orElseThrow(() ->
                                new InventoryNotFoundException(
                                        "Reservation not found: " + reservationId
                                )
                        );

        if (reservation.getBusinessReferenceType()
                != BusinessReferenceType.ONLINE_ORDER) {

            throw new ReservationConflictException(
                    "Order Service can release only ONLINE_ORDER reservations"
            );
        }

        // Reuse the existing release logic and its stock/audit operations.
        return releaseReservation(reservationId, null);
    }


    // =========================================================
    // EXPIRE RESERVATION
    // Called by the expiry scheduler.
    // =========================================================

    @Transactional
    public void expireReservation(Long reservationId) {

        InventoryReservation reservation =
                reservationRepository.findByIdForUpdate(
                        reservationId
                ).orElse(null);

        if (reservation == null
                || reservation.getStatus() != ReservationStatus.RESERVED) {
            return;
        }

        LocalDateTime now = applicationNow();

        if (reservation.getExpiresAt() == null
                || reservation.getExpiresAt().isAfter(now)) {
            return;
        }

        releaseLockedReservation(
                reservation,
                ReservationStatus.EXPIRED,
                null,
                now
        );
    }


    // =========================================================
    // INTERNAL RELEASE / EXPIRY PROCESSING
    // =========================================================

    private void releaseLockedReservation(
            InventoryReservation reservation,
            ReservationStatus finalStatus,
            Long actorEmployeeAccountId,
            LocalDateTime now) {

        List<InventoryReservationItem> items =
                reservationItemRepository
                        .findByReservation_IdOrderByProductIdAsc(
                                reservation.getId()
                        );

        List<Long> productIds = items.stream()
                .map(InventoryReservationItem::getProductId)
                .toList();

        List<StoreInventory> stockRows =
                lockReservationInventory(
                        reservation,
                        productIds
                );

        Map<Long, InventoryReservationItem> itemMap =
                new LinkedHashMap<>();

        for (InventoryReservationItem item : items) {
            itemMap.put(item.getProductId(), item);
        }

        Map<Long, StockSnapshot> snapshots =
                new LinkedHashMap<>();

        for (StoreInventory stock : stockRows) {

            InventoryReservationItem item =
                    itemMap.get(stock.getProductId());

            BigDecimal quantity = item.getQuantity();

            BigDecimal onHandBefore =
                    stock.getOnHandQuantity();

            BigDecimal reservedBefore =
                    stock.getReservedQuantity();

            if (reservedBefore.compareTo(quantity) < 0) {

                throw new ReservationConflictException(
                        "Reserved quantity is inconsistent for product "
                                + stock.getProductId()
                );
            }

            snapshots.put(
                    stock.getProductId(),
                    new StockSnapshot(
                            stock,
                            onHandBefore,
                            reservedBefore,
                            quantity
                    )
            );

            // Release reservation without changing on-hand stock.
            stock.setReservedQuantity(
                    reservedBefore.subtract(quantity)
            );
        }

        inventoryRepository.saveAllAndFlush(stockRows);

        for (StoreInventory stock : stockRows) {
            entityManager.refresh(stock);
        }

        String operation = finalStatus == ReservationStatus.EXPIRED
                ? "EXPIRE"
                : "RELEASE";

        for (StockSnapshot snapshot : snapshots.values()) {

            InventoryTransaction transaction =
                    createTransaction(
                            reservation,
                            snapshot,
                            InventoryTransactionType.RESERVATION_RELEASED,
                            snapshot.quantity().negate(),
                            actorEmployeeAccountId,
                            "Reservation " + finalStatus.name().toLowerCase()
                    );

            String key = "RES-" + operation + "-" + reservation.getId()
                    + "-" + snapshot.stock().getProductId();

            // A reactivated online order reuses the reservation ID. Its persisted
            // deadline distinguishes expiry cycles and stays stable across retries.
            if (finalStatus == ReservationStatus.EXPIRED
                    && reservation.getBusinessReferenceType() == BusinessReferenceType.ONLINE_ORDER) {
                key += "-" + reservation.getExpiresAt();
            }

            transaction.setIdempotencyKey(key);
            transactionRepository.save(transaction);
        }

        reservation.setStatus(finalStatus);
        reservation.setReleasedAt(now);

        reservationRepository.saveAndFlush(reservation);

        createReservationOutboxEvent(
                reservation,
                finalStatus == ReservationStatus.EXPIRED
                        ? "InventoryReservationExpired"
                        : "InventoryReservationReleased",
                snapshots
        );
    }


    // =========================================================
    // LOCK INVENTORY ROWS
    // =========================================================

    private List<StoreInventory> lockReservationInventory(
            InventoryReservation reservation,
            List<Long> productIds) {

        if (productIds.isEmpty()) {

            throw new ReservationConflictException(
                    "Reservation has no items"
            );
        }

        List<StoreInventory> stockRows =
                inventoryRepository
                        .findAllByStoreIdAndProductIdsForUpdate(
                                reservation.getStoreId(),
                                productIds
                        );

        if (stockRows.size() != productIds.size()) {

            throw new InventoryNotFoundException(
                    "One or more inventory records are missing for reservation "
                            + reservation.getId()
            );
        }

        return stockRows;
    }


    // =========================================================
    // INVENTORY TRANSACTION CREATION
    // =========================================================

    private InventoryTransaction createTransaction(
            InventoryReservation reservation,
            StockSnapshot snapshot,
            InventoryTransactionType type,
            BigDecimal quantityDelta,
            Long actorEmployeeAccountId,
            String reason) {

        InventoryTransaction transaction =
                new InventoryTransaction();

        transaction.setStoreId(
                snapshot.stock().getStoreId()
        );

        transaction.setProductId(
                snapshot.stock().getProductId()
        );

        transaction.setTransactionType(type);

        transaction.setQuantityDelta(quantityDelta);

        transaction.setOnHandBefore(
                snapshot.onHandBefore()
        );

        transaction.setOnHandAfter(
                snapshot.stock().getOnHandQuantity()
        );

        transaction.setReservedBefore(
                snapshot.reservedBefore()
        );

        transaction.setReservedAfter(
                snapshot.stock().getReservedQuantity()
        );

        transaction.setReferenceType(
                reservation.getBusinessReferenceType().name()
        );

        transaction.setReferenceId(
                reservation.getBusinessReferenceId()
        );

        transaction.setActorEmployeeAccountId(actorEmployeeAccountId);
        transaction.setReason(reason);

        return transaction;
    }


    // =========================================================
    // VALIDATE AND NORMALIZE REQUEST ITEMS
    // =========================================================

    private Map<Long, BigDecimal> validateAndNormalizeItems(
            InventoryReservationRequest request) {

        if (request == null
                || request.businessReferenceType() == null
                || request.businessReferenceId() == null
                || request.businessReferenceId() <= 0
                || request.storeId() == null
                || request.storeId() <= 0
                || request.idempotencyKey() == null
                || request.idempotencyKey().isBlank()
                || request.items() == null
                || request.items().isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid reservation request"
            );
        }

        Map<Long, BigDecimal> normalizedItems =
                new TreeMap<>();

        for (InventoryReservationItemRequest item : request.items()) {

            if (item == null
                    || item.productId() == null
                    || item.productId() <= 0
                    || item.quantity() == null
                    || item.quantity().signum() <= 0
                    || item.quantity().scale() > 3
                    || item.quantity().precision() > 12) {

                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid reservation product or quantity"
                );
            }

            if (normalizedItems.putIfAbsent(
                    item.productId(),
                    item.quantity()
            ) != null) {

                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Duplicate product ID in reservation: "
                                + item.productId()
                );
            }
        }

        return new LinkedHashMap<>(normalizedItems);
    }


    // =========================================================
    // IDEMPOTENCY REPLAY VALIDATION
    // =========================================================

    private InventoryReservationResponse handleIdempotencyReplay(
            InventoryReservation existing,
            InventoryReservationRequest request,
            Map<Long, BigDecimal> requestedItems) {

        Map<Long, BigDecimal> existingItems =
                new TreeMap<>();

        for (InventoryReservationItem item : existing.getItems()) {

            existingItems.put(
                    item.getProductId(),
                    item.getQuantity()
            );
        }

        boolean sameHeader =
                existing.getBusinessReferenceType()
                        == request.businessReferenceType()
                        && existing.getBusinessReferenceId()
                        .equals(request.businessReferenceId())
                        && existing.getStoreId().equals(request.storeId());

        boolean sameItems =
                sameQuantities(existingItems, requestedItems);

        if (!sameHeader || !sameItems) {

            throw new IdempotencyConflictException(
                    "Idempotency key was already used for a different reservation"
            );
        }

        return toResponse(existing);
    }

    private boolean sameQuantities(
            Map<Long, BigDecimal> first,
            Map<Long, BigDecimal> second) {

        if (!first.keySet().equals(second.keySet())) {
            return false;
        }

        for (Long productId : first.keySet()) {

            if (first.get(productId).compareTo(
                    second.get(productId)
            ) != 0) {
                return false;
            }
        }

        return true;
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

            // Allow reservations only for active stores.
            if (!"ACTIVE".equalsIgnoreCase(store.status())) {

                throw new ReservationConflictException(
                        "Inventory reservation is not allowed "
                                + "for an inactive store"
                );
            }

            return store;

        } catch (FeignException.NotFound exception) {

            throw new InventoryNotFoundException(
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


    // =========================================================
    // VERIFY PRODUCT THROUGH PRODUCT SERVICE
    // =========================================================

    private ProductServiceResponse verifyProduct(
            Long productId,
            String authorization,
            boolean internalCall) {

        try {

            ProductServiceResponse product =
                    productServiceClient.getProductById(
                            productId,
                            internalCall ? null : authorization
                    );

            if (product == null || product.id() == null) {

                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Product Service returned an invalid response"
                );
            }

            if (!Boolean.TRUE.equals(product.active())) {

                throw new ReservationConflictException(
                        "Cannot reserve inactive product: " + productId
                );
            }

            return product;

        } catch (FeignException.NotFound exception) {

            throw new InventoryNotFoundException(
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


    // =========================================================
    // OUTBOX EVENT
    // =========================================================

    private void createReservationOutboxEvent(
            InventoryReservation reservation,
            String eventType,
            Map<Long, StockSnapshot> snapshots) {

        String eventId = UUID.randomUUID().toString();

        Map<String, Object> payload =
                new LinkedHashMap<>();

        payload.put("eventId", eventId);
        payload.put("eventType", eventType);
        payload.put("reservationId", reservation.getId());

        payload.put(
                "businessReferenceType",
                reservation.getBusinessReferenceType().name()
        );

        payload.put(
                "businessReferenceId",
                reservation.getBusinessReferenceId()
        );

        payload.put("storeId", reservation.getStoreId());
        payload.put("status", reservation.getStatus().name());
        payload.put("expiresAt", reservation.getExpiresAt());
        payload.put("occurredAt", java.time.Instant.now().toString());

        List<Map<String, Object>> eventItems =
                new ArrayList<>();

        for (StockSnapshot snapshot : snapshots.values()) {

            Map<String, Object> item =
                    new LinkedHashMap<>();

            item.put(
                    "productId",
                    snapshot.stock().getProductId()
            );

            item.put("quantity", snapshot.quantity());

            item.put(
                    "onHandQuantity",
                    snapshot.stock().getOnHandQuantity()
            );

            item.put(
                    "reservedQuantity",
                    snapshot.stock().getReservedQuantity()
            );

            item.put(
                    "availableQuantity",
                    snapshot.stock().getAvailableQuantity()
            );

            eventItems.add(item);
        }

        payload.put("items", eventItems);

        OutboxEvent event = new OutboxEvent();

        event.setEventId(eventId);
        event.setAggregateType("INVENTORY_RESERVATION");
        event.setAggregateId(reservation.getId());
        event.setEventType(eventType);

        event.setPayload(
                objectMapper.valueToTree(payload)
        );

        event.setPublishStatus(OutboxPublishStatus.PENDING);
        event.setRetryCount(0);

        outboxEventRepository.save(event);
    }


    // =========================================================
    // RESPONSE MAPPING
    // =========================================================

    private InventoryReservationResponse toResponse(
            InventoryReservation reservation) {

        List<InventoryReservationResponse.Item> items =
                reservation.getItems()
                        .stream()
                        .sorted(java.util.Comparator.comparing(
                                InventoryReservationItem::getProductId
                        ))
                        .map(item ->
                                new InventoryReservationResponse.Item(
                                        item.getProductId(),
                                        item.getQuantity()
                                )
                        )
                        .toList();

        return new InventoryReservationResponse(
                reservation.getId(),
                reservation.getBusinessReferenceType(),
                reservation.getBusinessReferenceId(),
                reservation.getStoreId(),
                reservation.getStatus(),
                reservation.getIdempotencyKey(),
                reservation.getExpiresAt(),
                reservation.getCommittedAt(),
                reservation.getReleasedAt(),
                reservation.getCreatedAt(),
                reservation.getUpdatedAt(),
                items
        );
    }


    private LocalDateTime applicationNow() {
        return LocalDateTime.now();
    }


    private record StockSnapshot(
            StoreInventory stock,
            BigDecimal onHandBefore,
            BigDecimal reservedBefore,
            BigDecimal quantity
    ) {
    }
}
