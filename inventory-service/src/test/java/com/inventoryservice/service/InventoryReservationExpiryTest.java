package com.inventoryservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventoryservice.client.ProductServiceClient;
import com.inventoryservice.client.StoreServiceClient;
import com.inventoryservice.dto.ProductServiceResponse;
import com.inventoryservice.dto.StoreServiceResponse;
import com.inventoryservice.model.InventoryReservation;
import com.inventoryservice.model.InventoryReservationItem;
import com.inventoryservice.model.InventoryTransaction;
import com.inventoryservice.model.OutboxEvent;
import com.inventoryservice.model.StoreInventory;
import com.inventoryservice.model.enums.BusinessReferenceType;
import com.inventoryservice.model.enums.ReservationStatus;
import com.inventoryservice.repository.InventoryReservationItemRepository;
import com.inventoryservice.repository.InventoryReservationRepository;
import com.inventoryservice.repository.InventoryTransactionRepository;
import com.inventoryservice.repository.OutboxEventRepository;
import com.inventoryservice.repository.StoreInventoryRepository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class InventoryReservationExpiryTest {

    private static final LocalDateTime FIRST = LocalDateTime.parse("2024-01-01T10:00:00.123456");
    private final InventoryReservation reservation = new InventoryReservation();
    private final StoreInventory stock = new StoreInventory();
    private final InventoryTransactionRepository transactions = mock(InventoryTransactionRepository.class);
    private final OutboxEventRepository events = mock(OutboxEventRepository.class);
    private InventoryReservationService service;

    @BeforeEach
    void setUp() {
        var reservations = mock(InventoryReservationRepository.class);
        var items = mock(InventoryReservationItemRepository.class);
        var inventory = mock(StoreInventoryRepository.class);
        var stores = mock(StoreServiceClient.class);
        var products = mock(ProductServiceClient.class);
        service = new InventoryReservationService(reservations, items, inventory, transactions,
                events, stores, products, mock(ObjectMapper.class), mock(EntityManager.class));

        reservation.setId(5L);
        reservation.setStoreId(1L);
        reservation.setBusinessReferenceType(BusinessReferenceType.ONLINE_ORDER);
        reservation.setBusinessReferenceId(73L);
        reservation.setExpiresAt(FIRST);
        var item = new InventoryReservationItem();
        item.setProductId(7L);
        item.setQuantity(BigDecimal.ONE);
        reservation.addItem(item);
        stock.setStoreId(1L);
        stock.setProductId(7L);
        stock.setOnHandQuantity(BigDecimal.TEN);
        stock.setReservedQuantity(BigDecimal.ONE);

        when(reservations.findByIdForUpdate(5L)).thenReturn(Optional.of(reservation));
        when(items.findByReservation_IdOrderByProductIdAsc(5L)).thenReturn(reservation.getItems());
        when(inventory.findAllByStoreIdAndProductIdsForUpdate(1L, List.of(7L)))
                .thenReturn(List.of(stock));
        when(stores.getStoreByIdInternal(1L, null))
                .thenReturn(new StoreServiceResponse(1L, "S1", "Store", true, "ACTIVE", "UTC"));
        when(products.getProductById(7L, null))
                .thenReturn(new ProductServiceResponse(7L, "Product", "unit", true));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void reactivatedOrderCanExpireAgainThroughSchedulerOrLateCommit(boolean lateCommit) {
        service.expireReservation(5L);
        assertEquals(ReservationStatus.EXPIRED, reservation.getStatus());
        assertEquals(BigDecimal.ZERO, stock.getReservedQuantity());

        service.renewOnlineOrderReservation(5L);
        assertEquals(ReservationStatus.RESERVED, reservation.getStatus());
        assertNull(reservation.getReleasedAt());
        assertEquals(BigDecimal.ONE, stock.getReservedQuantity());
        service.expireReservation(5L); // A stale scan must respect the renewed deadline.
        assertEquals(ReservationStatus.RESERVED, reservation.getStatus());

        // Make the second deadline due without sleeping for the reservation TTL.
        var second = FIRST.plusMinutes(15);
        reservation.setExpiresAt(second);
        if (lateCommit) {
            assertEquals(ReservationStatus.EXPIRED, service.commitReservation(5L, null).status());
        } else {
            service.expireReservation(5L);
        }
        service.expireReservation(5L); // A repeated scheduler call must be a no-op.

        assertEquals(ReservationStatus.EXPIRED, reservation.getStatus());
        assertNull(reservation.getCommittedAt());
        assertEquals(BigDecimal.ZERO, stock.getReservedQuantity());
        assertEquals(BigDecimal.TEN, stock.getOnHandQuantity());
        var audit = ArgumentCaptor.forClass(InventoryTransaction.class);
        verify(transactions, times(3)).save(audit.capture());
        assertEquals("RES-EXPIRE-5-7-" + FIRST, audit.getAllValues().get(0).getIdempotencyKey());
        assertEquals("RES-EXPIRE-5-7-" + second, audit.getAllValues().get(2).getIdempotencyKey());
        var event = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(events, times(3)).save(event.capture());
        assertEquals(List.of("InventoryReservationExpired", "InventoryReservationReactivated",
                        "InventoryReservationExpired"),
                event.getAllValues().stream().map(OutboxEvent::getEventType).toList());
    }

    @Test
    void manualReleaseKeepsItsOriginalKey() {
        service.releaseReservation(5L, 42L);
        service.releaseReservation(5L, 42L);
        assertEquals(ReservationStatus.RELEASED, reservation.getStatus());
        var audit = ArgumentCaptor.forClass(InventoryTransaction.class);
        verify(transactions).save(audit.capture());
        assertEquals("RES-RELEASE-5-7", audit.getValue().getIdempotencyKey());
    }

    @Test
    void posExpiryKeepsItsOriginalKey() {
        reservation.setBusinessReferenceType(BusinessReferenceType.POS_SALE);
        service.expireReservation(5L);
        var audit = ArgumentCaptor.forClass(InventoryTransaction.class);
        verify(transactions).save(audit.capture());
        assertEquals("RES-EXPIRE-5-7", audit.getValue().getIdempotencyKey());
    }
}
