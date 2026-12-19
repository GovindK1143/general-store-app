package com.inventoryservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventoryservice.client.ProductServiceClient;
import com.inventoryservice.client.StoreServiceClient;
import com.inventoryservice.dto.PosStockSaleRequest;
import com.inventoryservice.dto.StoreServiceResponse;
import com.inventoryservice.exception.IdempotencyConflictException;
import com.inventoryservice.model.InventoryTransaction;
import com.inventoryservice.model.StoreInventory;
import com.inventoryservice.model.enums.InventoryTransactionType;
import com.inventoryservice.repository.InventoryTransactionRepository;
import com.inventoryservice.repository.OutboxEventRepository;
import com.inventoryservice.repository.StoreInventoryRepository;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PosStockDeductionTests {

    @Mock
    private StoreInventoryRepository inventoryRepository;

    @Mock
    private InventoryTransactionRepository transactionRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private StoreServiceClient storeServiceClient;

    @Mock
    private ProductServiceClient productServiceClient;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private EntityManager entityManager;

    private InventoryService inventoryService;

    @BeforeEach
    void setUp() {
        inventoryService = new InventoryService(
                inventoryRepository,
                transactionRepository,
                outboxEventRepository,
                storeServiceClient,
                productServiceClient,
                objectMapper,
                entityManager
        );

        ReflectionTestUtils.setField(
                inventoryService,
                "posServiceKey",
                "test-pos-key"
        );
    }

    @Test
    void rejectsSaleWhenAvailableStockIsLessThanRequestedQuantity() {

        StoreInventory inventory = inventory(5, 2, 3);

        when(transactionRepository.findByIdempotencyKey("pos-100-product-7"))
                .thenReturn(Optional.empty(), Optional.empty());

        when(storeServiceClient.getStoreByIdForPos(1L, "test-pos-key"))
                .thenReturn(new StoreServiceResponse(
                        1L,
                        "QM-001",
                        "QuickMart",
                        true,
                        "ACTIVE",
                        "Asia/Kolkata"
                ));

        when(inventoryRepository.findByStoreIdAndProductIdForUpdate(1L, 7L))
                .thenReturn(Optional.of(inventory));

        PosStockSaleRequest request = new PosStockSaleRequest(
                new BigDecimal("4.000"),
                100L,
                55L,
                "pos-100-product-7"
        );

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> inventoryService.deductPosSaleStock(1L, 7L, request)
        );

        assertEquals(409, exception.getStatusCode().value());
        assertEquals(
                new BigDecimal("5.000"),
                inventory.getOnHandQuantity()
        );

        verify(inventoryRepository, never())
                .saveAndFlush(any(StoreInventory.class));

        verify(transactionRepository, never())
                .saveAndFlush(any(InventoryTransaction.class));
    }

    @Test
    void returnsCurrentInventoryForAnAlreadyProcessedIdenticalRequest() {

        InventoryTransaction previous = new InventoryTransaction();
        previous.setStoreId(1L);
        previous.setProductId(7L);
        previous.setTransactionType(InventoryTransactionType.POS_SALE);
        previous.setQuantityDelta(new BigDecimal("-2.000"));
        previous.setReferenceId(100L);
        previous.setActorUserId(55L);

        StoreInventory inventory = inventory(8, 1, 7);

        when(transactionRepository.findByIdempotencyKey("pos-100-product-7"))
                .thenReturn(Optional.of(previous));

        when(inventoryRepository.findByStoreIdAndProductId(1L, 7L))
                .thenReturn(Optional.of(inventory));

        var result = inventoryService.deductPosSaleStock(
                1L,
                7L,
                new PosStockSaleRequest(
                        new BigDecimal("2.000"),
                        100L,
                        55L,
                        "pos-100-product-7"
                )
        );

        assertEquals(
                new BigDecimal("8.000"),
                result.onHandQuantity()
        );

        verify(storeServiceClient, never())
                .getStoreByIdForPos(any(), any());

        verify(inventoryRepository, never())
                .saveAndFlush(any(StoreInventory.class));
    }

    @Test
    void rejectsReusingAnIdempotencyKeyForAnotherQuantity() {

        InventoryTransaction previous = new InventoryTransaction();
        previous.setStoreId(1L);
        previous.setProductId(7L);
        previous.setTransactionType(InventoryTransactionType.POS_SALE);
        previous.setQuantityDelta(new BigDecimal("-2.000"));
        previous.setReferenceId(100L);
        previous.setActorUserId(55L);

        when(transactionRepository.findByIdempotencyKey("pos-100-product-7"))
                .thenReturn(Optional.of(previous));

        assertThrows(
                IdempotencyConflictException.class,
                () -> inventoryService.deductPosSaleStock(
                        1L,
                        7L,
                        new PosStockSaleRequest(
                                new BigDecimal("3.000"),
                                100L,
                                55L,
                                "pos-100-product-7"
                        )
                )
        );
    }

    private StoreInventory inventory(
            int onHand,
            int reserved,
            int available) {

        StoreInventory inventory = new StoreInventory();
        inventory.setId(10L);
        inventory.setStoreId(1L);
        inventory.setProductId(7L);
        inventory.setOnHandQuantity(new BigDecimal(onHand + ".000"));
        inventory.setReservedQuantity(new BigDecimal(reserved + ".000"));
        inventory.setAvailableQuantity(new BigDecimal(available + ".000"));
        inventory.setLowStockThreshold(BigDecimal.ZERO);
        inventory.setVersion(1L);

        return inventory;
    }
}