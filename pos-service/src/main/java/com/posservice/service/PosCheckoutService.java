package com.posservice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import com.posservice.client.InventoryServiceClient;
import com.posservice.client.StoreServiceClient;
import com.posservice.dto.*;
import com.posservice.model.Invoice;
import com.posservice.model.InvoiceItem;
import com.posservice.model.PosTransaction;
import com.posservice.model.PosTransactionItem;
import com.posservice.repository.InvoiceRepository;
import com.posservice.repository.PosTransactionRepository;
import com.posservice.security.PosUserPrincipal;

import feign.FeignException;
import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PosCheckoutService {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final PosTransactionRepository transactionRepository;
    private final InvoiceRepository invoiceRepository;
    private final InventoryServiceClient inventoryServiceClient;
    private final StoreServiceClient storeServiceClient;
    private final PosStoreContextService storeContextService;
    private final com.posservice.dashboard.DrawerService drawer;
    private final com.posservice.dashboard.DashboardUpdates updates;

    @Value("${quickmart.security.internal.inventory-service-key}")
    private String inventoryServiceKey;

    @Value("${quickmart.security.internal.store-service-key}")
    private String storeServiceKey;

    @Transactional
    public PosCheckoutResponse checkout(
            PosUserPrincipal principal,
            Long saleId,
            CheckoutPosSaleRequest request) {

        PosTransaction sale = transactionRepository.findByIdForUpdate(saleId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "POS sale not found"));

        verifyOwnership(principal, sale);

        storeContextService.resolveContext(principal, sale.getStoreId());

        if (sale.getItems() == null || sale.getItems().isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Cannot checkout an empty cart");
        }

        if ("COMPLETED".equals(sale.getTransactionStatus())) {
            Invoice invoice = invoiceRepository.findByPosTransactionId(saleId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.INTERNAL_SERVER_ERROR,
                            "Completed sale invoice is missing"));

            return new PosCheckoutResponse(
                    "Sale was already completed",
                    true,
                    toSaleResponse(sale),
                    toInvoiceResponse(invoice)
            );
        }

        if ("VOIDED".equals(sale.getTransactionStatus())
                || "REFUNDED".equals(sale.getTransactionStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "This sale cannot be checked out");
        }

        validatePayment(sale, request);

        InternalStoreResponse store;

        try {
            store = storeServiceClient.getStoreForPos(
                    sale.getStoreId(),
                    storeServiceKey
            );
        } catch (FeignException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to verify store details before checkout"
            );
        }

        if (store == null
                || store.storeName() == null
                || store.getFullAddress().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Store name and address are required for invoicing"
            );
        }

        /*
         * Record payment confirmation before calling Inventory Service.
         * If Inventory Service is temporarily unavailable, the transaction
         * commits as PAYMENT_PENDING with payment SUCCESS and can be retried.
         */
        if (!"SUCCESS".equals(sale.getPaymentStatus())) {
            sale.setPaymentMethod(request.paymentMethod());
            sale.setPaymentReference(cleanReference(request.paymentReference()));
            sale.setPaymentStatus("SUCCESS");
            sale.setPaymentConfirmedAt(LocalDateTime.now());

            if ("CASH".equals(request.paymentMethod())) {
                sale.setCashReceived(request.cashReceived());
                sale.setChangeReturned(
                        money(request.cashReceived().subtract(sale.getTotalAmount())));
            } else {
                sale.setCashReceived(null);
                sale.setChangeReturned(null);
            }
            drawer.recordPayment(sale);
        } else {
            validateSamePayment(sale, request);
        }

        sale.setTransactionStatus("PAYMENT_PENDING");
        transactionRepository.saveAndFlush(sale);
        updates.changed();

        String inventoryIdempotencyKey =
                "POSSALE-" + sale.getId() + "-" + sale.getPosTransactionNumber();

        List<PosStockSaleItemRequest> inventoryItems = sale.getItems().stream()
                .map(item -> new PosStockSaleItemRequest(
                        item.getProductId(),
                        item.getQuantity()))
                .toList();

        PosStockBatchSaleResponse inventoryResult;

        try {
            inventoryResult = inventoryServiceClient.deductPosSaleBatch(
                    sale.getStoreId(),
                    sale.getId(),
                    inventoryServiceKey,
                    inventoryIdempotencyKey,
                    new PosStockBatchSaleRequest(
                            sale.getEmployeeAccountId(),
                            inventoryItems
                    )
            );
        } catch (FeignException ex) {
            sale.setInventoryDeductionStatus("FAILED");
            sale.setTransactionStatus("PAYMENT_PENDING");
            transactionRepository.save(sale);

            return new PosCheckoutResponse(
                    "Payment is recorded, but inventory deduction could not be confirmed. "
                            + "Retry checkout; do not collect payment again.",
                    false,
                    toSaleResponse(sale),
                    null
            );
        }

        if (inventoryResult == null
                || !("DEDUCTED".equals(inventoryResult.status())
                || "ALREADY_DEDUCTED".equals(inventoryResult.status()))) {

            sale.setInventoryDeductionStatus("FAILED");
            sale.setTransactionStatus("PAYMENT_PENDING");
            transactionRepository.save(sale);

            return new PosCheckoutResponse(
                    "Payment is recorded, but inventory deduction is not confirmed. "
                            + "Retry checkout; do not collect payment again.",
                    false,
                    toSaleResponse(sale),
                    null
            );
        }

        sale.setInventoryDeductionStatus("SUCCESS");

        Invoice invoice = invoiceRepository.findByPosTransactionId(saleId)
                .orElseGet(() -> createInvoice(sale, store));

        sale.setTransactionStatus("COMPLETED");
        sale.setCompletedAt(LocalDateTime.now());

        transactionRepository.save(sale);

        return new PosCheckoutResponse(
                "Sale completed successfully",
                true,
                toSaleResponse(sale),
                toInvoiceResponse(invoice)
        );
    }

    @Transactional(readOnly = true)
    public PosReceiptResponse getReceipt(
            PosUserPrincipal principal,
            Long saleId) {

        PosTransaction sale = transactionRepository.findById(saleId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "POS sale not found"));

        verifyOwnership(principal, sale);
        storeContextService.resolveContext(principal, sale.getStoreId());

        if (!"COMPLETED".equals(sale.getTransactionStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Receipt is available only after sale completion");
        }

        Invoice invoice = invoiceRepository.findByPosTransactionId(saleId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Invoice not found"));

        InternalStoreResponse store;

        try {
            store = storeServiceClient.getStoreForPos(
                    sale.getStoreId(), storeServiceKey);
        } catch (FeignException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Unable to retrieve store details for receipt");
        }

        List<PosInvoiceItemResponse> items = invoice.getItems().stream()
                .map(this::toInvoiceItemResponse)
                .toList();

        return new PosReceiptResponse(
                "QUICKMART TAX INVOICE",
                invoice.getInvoiceNumber(),
                sale.getPosTransactionNumber(),
                store.storeName(),
                store.getFullAddress(),
                store.gstin(),
                invoice.getIssuedAt(),
                principal.getUsername(),
                sale.getPaymentMethod(),
                sale.getPaymentReference(),
                sale.getSubtotal(),
                sale.getDiscountAmount(),
                sale.getTaxableAmount(),
                sale.getCgstAmount(),
                sale.getSgstAmount(),
                sale.getIgstAmount(),
                sale.getTaxAmount(),
                sale.getTotalAmount(),
                sale.getCashReceived(),
                sale.getChangeReturned(),
                items
        );
    }

    private void validatePayment(
            PosTransaction sale,
            CheckoutPosSaleRequest request) {

        if ("DRAFT".equals(sale.getTransactionStatus())) {
            // Initial checkout.
        } else if (!"PAYMENT_PENDING".equals(sale.getTransactionStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Sale is not in a checkout state");
        }

        if ("CASH".equals(request.paymentMethod())) {
            if (request.cashReceived() == null
                    || request.cashReceived().compareTo(sale.getTotalAmount()) < 0) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Cash received must be equal to or greater than the bill total");
            }
        } else {
            if (request.paymentReference() == null
                    || request.paymentReference().isBlank()) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Payment reference is required for UPI and card payments");
            }
        }
    }

    private void validateSamePayment(
            PosTransaction sale,
            CheckoutPosSaleRequest request) {

        if (!request.paymentMethod().equals(sale.getPaymentMethod())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment method does not match the previously confirmed payment");
        }

        if (!"CASH".equals(request.paymentMethod())
                && !cleanReference(request.paymentReference())
                .equals(sale.getPaymentReference())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment reference does not match the previously confirmed payment");
        }
    }

    private Invoice createInvoice(
            PosTransaction sale,
            InternalStoreResponse store) {

        Invoice invoice = new Invoice();

        invoice.setPosTransaction(sale);
        invoice.setStoreId(sale.getStoreId());

        // Store details already verified before inventory deduction.
        invoice.setSellerNameSnapshot(store.storeName());
        invoice.setSellerAddressSnapshot(store.getFullAddress());
        invoice.setSellerGstinSnapshot(store.gstin());

        // Invoice totals
        invoice.setTaxableAmount(sale.getTaxableAmount());
        invoice.setCgstAmount(sale.getCgstAmount());
        invoice.setSgstAmount(sale.getSgstAmount());
        invoice.setIgstAmount(sale.getIgstAmount());
        invoice.setTotalTax(sale.getTaxAmount());
        invoice.setGrandTotal(sale.getTotalAmount());

        // Unique invoice number for this store and transaction.
        String date = LocalDate.now().format(
                DateTimeFormatter.BASIC_ISO_DATE
        );

        invoice.setInvoiceNumber(
                "QM-" + sale.getStoreId() + "-" + date + "-" + sale.getId()
        );

        List<InvoiceItem> invoiceItems = new ArrayList<>();

        for (PosTransactionItem saleItem : sale.getItems()) {

            InvoiceItem item = new InvoiceItem();

            item.setInvoice(invoice);
            item.setProductId(saleItem.getProductId());
            item.setProductNameSnapshot(saleItem.getProductNameSnapshot());
            item.setSkuSnapshot(saleItem.getSkuSnapshot());
            item.setHsnCodeSnapshot(saleItem.getHsnCodeSnapshot());

            item.setQuantity(saleItem.getQuantity());
            item.setUnitPriceInclusive(saleItem.getUnitPriceInclusive());

            item.setTaxableAmount(saleItem.getTaxableAmount());
            item.setGstRate(saleItem.getGstRate());

            item.setCgstAmount(saleItem.getCgstAmount());
            item.setSgstAmount(saleItem.getSgstAmount());
            item.setIgstAmount(saleItem.getIgstAmount());

            item.setLineTotal(saleItem.getLineTotal());

            invoiceItems.add(item);
        }

        invoice.setItems(invoiceItems);

        return invoiceRepository.save(invoice);
    }

    private PosInvoiceResponse toInvoiceResponse(Invoice invoice) {

        return new PosInvoiceResponse(
                invoice.getId(),
                invoice.getInvoiceNumber(),
                invoice.getPosTransaction().getId(),
                invoice.getStoreId(),
                invoice.getSellerNameSnapshot(),
                invoice.getSellerAddressSnapshot(),
                invoice.getSellerGstinSnapshot(),
                invoice.getTaxableAmount(),
                invoice.getCgstAmount(),
                invoice.getSgstAmount(),
                invoice.getIgstAmount(),
                invoice.getTotalTax(),
                invoice.getGrandTotal(),
                invoice.getIssuedAt(),
                invoice.getItems().stream()
                        .map(this::toInvoiceItemResponse)
                        .toList()
        );
    }

    private PosInvoiceItemResponse toInvoiceItemResponse(InvoiceItem item) {
        return new PosInvoiceItemResponse(
                item.getProductId(),
                item.getProductNameSnapshot(),
                item.getSkuSnapshot(),
                item.getHsnCodeSnapshot(),
                item.getQuantity(),
                item.getUnitPriceInclusive(),
                item.getTaxableAmount(),
                item.getGstRate(),
                item.getCgstAmount(),
                item.getSgstAmount(),
                item.getIgstAmount(),
                item.getLineTotal()
        );
    }

    private PosSaleResponse toSaleResponse(PosTransaction sale) {
        List<PosSaleItemResponse> items = sale.getItems().stream()
                .map(item -> new PosSaleItemResponse(
                        item.getId(),
                        item.getProductId(),
                        item.getSkuSnapshot(),
                        item.getBarcodeSnapshot(),
                        item.getProductNameSnapshot(),
                        item.getUnitSnapshot(),
                        item.getHsnCodeSnapshot(),
                        item.getQuantity(),
                        item.getUnitPriceInclusive(),
                        item.getGrossAmountInclusive(),
                        item.getDiscountAmount(),
                        item.getNetAmountInclusive(),
                        item.getGstRate(),
                        item.getTaxableAmount(),
                        item.getTaxAmount(),
                        item.getCgstAmount(),
                        item.getSgstAmount(),
                        item.getIgstAmount(),
                        item.getLineTotal()
                )).toList();

        return new PosSaleResponse(
                sale.getId(),
                sale.getPosTransactionNumber(),
                sale.getStoreId(),
                sale.getEmployeeAccountId(),
                sale.getTransactionStatus(),
                sale.getPaymentStatus(),
                sale.getInventoryDeductionStatus(),
                sale.getSubtotal(),
                sale.getDiscountAmount(),
                sale.getTaxableAmount(),
                sale.getTaxAmount(),
                sale.getCgstAmount(),
                sale.getSgstAmount(),
                sale.getIgstAmount(),
                sale.getTotalAmount(),
                sale.getCreatedAt(),
                items
        );
    }

    private void verifyOwnership(
            PosUserPrincipal principal,
            PosTransaction sale) {

        if (principal == null
                || !principal.getEmployeeAccountId()
                .equals(sale.getEmployeeAccountId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "This POS sale belongs to another employee");
        }
    }

    private String cleanReference(String reference) {
        return reference == null ? "" : reference.trim();
    }

    private BigDecimal money(BigDecimal value) {
        return value == null ? ZERO
                : value.setScale(2, RoundingMode.HALF_UP);
    }
}