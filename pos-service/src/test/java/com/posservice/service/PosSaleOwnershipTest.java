package com.posservice.service;

import com.posservice.client.InventoryServiceClient;
import com.posservice.client.StoreServiceClient;
import com.posservice.dto.*;
import com.posservice.model.Invoice;
import com.posservice.model.PosTransaction;
import com.posservice.model.PosTransactionItem;
import com.posservice.repository.InvoiceRepository;
import com.posservice.repository.PosTransactionRepository;
import com.posservice.security.PosUserPrincipal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** In-memory service tests. No database, credentials, or running services required. */
class PosSaleOwnershipTest {
    private static final BigDecimal PRICE = new BigDecimal("110.00");
    private static final CheckoutPosSaleRequest CASH = new CheckoutPosSaleRequest("CASH", PRICE, null);
    private final PosTransactionRepository sales = mock(PosTransactionRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final PosProductStockService stock = mock(PosProductStockService.class);
    private final PosStoreContextService context = mock(PosStoreContextService.class);
    private final InventoryServiceClient inventory = mock(InventoryServiceClient.class);
    private final StoreServiceClient stores = mock(StoreServiceClient.class);
    private final PosCartService cart = new PosCartService(sales, stock, context);
    private final PosCheckoutService checkout = new PosCheckoutService(sales, invoices, inventory, stores, context, mock(com.posservice.dashboard.DrawerService.class), mock(com.posservice.dashboard.DashboardUpdates.class));

    private static PosUserPrincipal cashier(long account) {
        return new PosUserPrincipal(account, "cashier" + account + "@example.test", "STORE_EMPLOYEE");
    }

    private PosTransaction bill(long owner, String state) {
        PosTransaction sale = new PosTransaction();
        sale.setId(owner == 2 ? 48L : 49L);
        sale.setStoreId(1L);
        sale.setEmployeeAccountId(owner);
        sale.setPosTransactionNumber("POS-FIXTURE-" + sale.getId());
        sale.setTransactionStatus(state);
        sale.setTotalAmount(PRICE);
        sale.setSubtotal(PRICE);
        if (!"DRAFT".equals(state)) {
            sale.setPaymentMethod("CASH");
            sale.setPaymentStatus("SUCCESS");
            sale.setPaymentConfirmedAt(LocalDateTime.of(2026, 12, 30, 17, 11));
            sale.setCashReceived(PRICE);
            sale.setChangeReturned(BigDecimal.ZERO);
            sale.setInventoryDeductionStatus("COMPLETED".equals(state) ? "SUCCESS" : "FAILED");
        }
        if ("COMPLETED".equals(state)) {
            sale.setCompletedAt(sale.getPaymentConfirmedAt().plusSeconds(1));
        }
        PosTransactionItem line = new PosTransactionItem();
        line.setId(owner == 2 ? 11L : 12L);
        line.setPosTransaction(sale);
        line.setProductId(34L);
        line.setQuantity(BigDecimal.ONE);
        line.setUnitPriceInclusive(PRICE);
        line.setLineTotal(PRICE);
        sale.getItems().add(line);
        when(sales.findByIdForUpdate(sale.getId())).thenReturn(Optional.of(sale));
        return sale;
    }

    enum Action { ADD, UPDATE, REMOVE, CHECKOUT }

    private static Stream<Arguments> otherCashierCases() {
        return Stream.of(2L, 4L).flatMap(owner ->
            Stream.of("DRAFT", "PAYMENT_PENDING", "COMPLETED").flatMap(state ->
                Stream.of(Action.values()).map(action -> Arguments.of(owner, state, action))));
    }

    @ParameterizedTest(name = "Reject other cashier on owner {0}, {1}, {2}")
    @MethodSource("otherCashierCases")
    void rejectsAnotherCashierBeforeAnyWrite(long owner, String state, Action action) {
        var sale = bill(owner, state);
        var other = cashier(owner == 2 ? 4L : 2L);
        var id = sale.getId();
        var line = sale.getItems().get(0);
        var paidAt = sale.getPaymentConfirmedAt();
        var completedAt = sale.getCompletedAt();
        var payment = sale.getPaymentStatus();
        var deduction = sale.getInventoryDeductionStatus();

        var error = assertThrows(ResponseStatusException.class, () -> {
            switch (action) {
                case ADD -> cart.addItem(other, id, new AddPosSaleItemRequest(34L, BigDecimal.ONE));
                case UPDATE -> cart.updateItem(other, id, line.getId(),
                        new UpdatePosSaleItemRequest(BigDecimal.TEN));
                case REMOVE -> cart.removeItem(other, id, line.getId());
                case CHECKOUT -> checkout.checkout(other, id, CASH);
            }
        });
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verify(sales).findByIdForUpdate(id);
        verifyNoMoreInteractions(sales);
        verifyNoInteractions(invoices, inventory, stores, stock, context);
        assertEquals(state, sale.getTransactionStatus());
        assertEquals(payment, sale.getPaymentStatus());
        assertEquals(deduction, sale.getInventoryDeductionStatus());
        assertEquals(paidAt, sale.getPaymentConfirmedAt());
        assertEquals(completedAt, sale.getCompletedAt());
        assertEquals(PRICE, sale.getTotalAmount());
        assertEquals(List.of(line), sale.getItems());
        assertEquals(BigDecimal.ONE, line.getQuantity());
    }

    @ParameterizedTest
    @ValueSource(longs = {2, 4})
    void ownerCanEditOwnDraft(long owner) {
        var sale = bill(owner, "DRAFT");
        var user = cashier(owner);
        var line = sale.getItems().get(0);
        var product = new ProductCatalogResponse(34L, "Rice", null, null, null, null, "1 kg",
                PRICE, PRICE, 4, true, false, 0, "RICE-001", null, "1006", null, BigDecimal.valueOf(5), true);
        var available = new InventoryAvailabilityResponse(1L, 34L, BigDecimal.valueOf(4), true, false);
        when(stock.getProductById(user, 1L, 34L)).thenReturn(new PosProductStockResponse(product, available));

        var added = cart.addItem(user, sale.getId(), new AddPosSaleItemRequest(34L, BigDecimal.ONE));
        assertEquals(new BigDecimal("220.00"), added.totalAmount());
        var updated = cart.updateItem(user, sale.getId(), line.getId(), new UpdatePosSaleItemRequest(BigDecimal.ONE));
        assertEquals(PRICE, updated.totalAmount());
        var removed = cart.removeItem(user, sale.getId(), line.getId());
        assertTrue(removed.items().isEmpty());
        verify(sales, times(3)).save(sale);
        verifyNoInteractions(invoices, inventory);
    }

    @ParameterizedTest
    @ValueSource(longs = {2, 4})
    void ownerCanRecoverPendingPayment(long owner) {
        var sale = bill(owner, "PAYMENT_PENDING");
        var paidAt = sale.getPaymentConfirmedAt();
        when(stores.getStoreForPos(eq(1L), any())).thenReturn(new InternalStoreResponse(
                1L, "TEST", "Test store", "Test address", null, null, null, null, null, true, "ACTIVE", "Asia/Kolkata"));
        when(inventory.deductPosSaleBatch(eq(1L), eq(sale.getId()), any(), anyString(), any()))
                .thenReturn(new PosStockBatchSaleResponse(1L, sale.getId(), "DEDUCTED", List.of()));
        when(invoices.findByPosTransactionId(sale.getId())).thenReturn(Optional.empty());
        when(invoices.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = checkout.checkout(cashier(owner), sale.getId(), CASH);
        assertTrue(result.completed());
        assertEquals(paidAt, sale.getPaymentConfirmedAt());
        assertEquals(sale.getId(), result.invoice().saleId());
        assertEquals(PRICE, result.invoice().grandTotal());
        verify(inventory).deductPosSaleBatch(eq(1L), eq(sale.getId()), any(), anyString(), any());
        verify(invoices).save(any(Invoice.class));
    }

    @ParameterizedTest
    @ValueSource(longs = {2, 4})
    void ownerReplayReturnsExistingInvoiceWithoutAnotherDeduction(long owner) {
        var sale = bill(owner, "COMPLETED");
        var original = new Invoice();
        original.setPosTransaction(sale);
        original.setInvoiceNumber("TEST-" + sale.getId());
        when(invoices.findByPosTransactionId(sale.getId())).thenReturn(Optional.of(original));

        var result = checkout.checkout(cashier(owner), sale.getId(), CASH);
        assertTrue(result.completed());
        assertEquals(original.getInvoiceNumber(), result.invoice().invoiceNumber());
        verify(invoices).findByPosTransactionId(sale.getId());
        verify(sales).findByIdForUpdate(sale.getId());
        verifyNoMoreInteractions(sales, invoices);
        verifyNoInteractions(inventory, stores, stock);
    }
}
