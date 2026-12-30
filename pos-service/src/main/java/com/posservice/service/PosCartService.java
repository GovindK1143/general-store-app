package com.posservice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.posservice.dto.AddPosSaleItemRequest;
import com.posservice.dto.PosSaleItemResponse;
import com.posservice.dto.PosSaleResponse;
import com.posservice.dto.PosProductStockResponse;
import com.posservice.dto.UpdatePosSaleItemRequest;

import com.posservice.model.PosTransaction;
import com.posservice.model.PosTransactionItem;

import com.posservice.repository.PosTransactionRepository;

import com.posservice.security.PosUserPrincipal;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PosCartService {

    private static final int MONEY_SCALE = 2;
    private static final int QUANTITY_SCALE = 3;

    private static final BigDecimal ZERO =
            new BigDecimal("0.00");

    private final PosTransactionRepository transactionRepository;

    private final PosProductStockService productStockService;

    private final PosStoreContextService storeContextService;

    @Transactional
    public PosSaleResponse createCart(
            PosUserPrincipal principal,
            Long requestedStoreId) {

        var context =
                storeContextService.resolveContext(
                        principal,
                        requestedStoreId
                );

        PosTransaction transaction = new PosTransaction();

        String reference = UUID.randomUUID()
                .toString()
                .replace("-", "")
                .toUpperCase();

        transaction.setPosTransactionNumber(
                "POS-" + reference
        );

        transaction.setIdempotencyKey(
                "POS-CART-" + reference
        );

        transaction.setStoreId(context.storeId());

        transaction.setEmployeeAccountId(
                principal.getEmployeeAccountId()
        );

        transaction.setEmployeeUserId(null);

        transaction.setSubtotal(ZERO);
        transaction.setDiscountAmount(ZERO);
        transaction.setTaxableAmount(ZERO);
        transaction.setTaxAmount(ZERO);
        transaction.setCgstAmount(ZERO);
        transaction.setSgstAmount(ZERO);
        transaction.setIgstAmount(ZERO);
        transaction.setTotalAmount(ZERO);

        transaction.setTransactionStatus("DRAFT");
        transaction.setPaymentStatus("PENDING");
        transaction.setInventoryDeductionStatus("PENDING");

        transaction.setItems(new ArrayList<>());

        transactionRepository.save(transaction);

        return toResponse(transaction);
    }

    @Transactional
    public PosSaleResponse addItem(
            PosUserPrincipal principal,
            Long saleId,
            AddPosSaleItemRequest request) {

        PosTransaction transaction =
                getEditableSale(principal, saleId);

        PosProductStockResponse stockResponse =
                productStockService.getProductById(
                        principal,
                        transaction.getStoreId(),
                        request.productId()
                );

        var product = stockResponse.product();

        var inventory = stockResponse.inventory();

        if (!Boolean.TRUE.equals(product.active())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Product is not active"
            );
        }

        if (!Boolean.TRUE.equals(
                product.sellingPriceIncludesGst())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "POS requires GST-inclusive product pricing"
            );
        }

        BigDecimal available =
                inventory.availableQuantity() == null
                        ? BigDecimal.ZERO
                        : inventory.availableQuantity();

        PosTransactionItem existing =
                transaction.getItems().stream()
                        .filter(item ->
                                item.getProductId()
                                        .equals(product.id())
                        )
                        .findFirst()
                        .orElse(null);

        BigDecimal existingQuantity =
                existing == null
                        ? BigDecimal.ZERO
                        : existing.getQuantity();

        BigDecimal requestedQuantity =
                request.quantity().setScale(
                        QUANTITY_SCALE,
                        RoundingMode.HALF_UP
                );

        BigDecimal newQuantity =
                existingQuantity.add(requestedQuantity);

        if (newQuantity.compareTo(available) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Insufficient stock. Available quantity: "
                            + available
            );
        }

        if (existing == null) {

            existing = new PosTransactionItem();

            existing.setPosTransaction(transaction);
            existing.setProductId(product.id());
            existing.setSkuSnapshot(product.sku());
            existing.setBarcodeSnapshot(product.barcode());
            existing.setProductNameSnapshot(product.name());
            existing.setUnitSnapshot(product.unit());
            existing.setHsnCodeSnapshot(product.hsnCode());

            existing.setDiscountAmount(ZERO);

            transaction.getItems().add(existing);
        }

        existing.setQuantity(newQuantity);

        existing.setUnitPriceInclusive(
                money(product.sellingPrice())
        );

        existing.setGstRate(
                product.gstRate() == null
                        ? BigDecimal.ZERO
                        : product.gstRate()
        );

        recalculateItem(existing);

        recalculateTransaction(transaction);

        transactionRepository.save(transaction);

        return toResponse(transaction);
    }

    @Transactional
    public PosSaleResponse updateItem(
            PosUserPrincipal principal,
            Long saleId,
            Long itemId,
            UpdatePosSaleItemRequest request) {

        PosTransaction transaction =
                getEditableSale(principal, saleId);

        PosTransactionItem item =
                findItem(transaction, itemId);

        PosProductStockResponse stockResponse =
                productStockService.getProductById(
                        principal,
                        transaction.getStoreId(),
                        item.getProductId()
                );

        BigDecimal available =
                stockResponse.inventory().availableQuantity() == null
                        ? BigDecimal.ZERO
                        : stockResponse.inventory().availableQuantity();

        BigDecimal quantity =
                request.quantity().setScale(
                        QUANTITY_SCALE,
                        RoundingMode.HALF_UP
                );

        if (quantity.compareTo(available) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Insufficient stock. Available quantity: "
                            + available
            );
        }

        item.setQuantity(quantity);

        recalculateItem(item);

        recalculateTransaction(transaction);

        transactionRepository.save(transaction);

        return toResponse(transaction);
    }

    @Transactional
    public PosSaleResponse removeItem(
            PosUserPrincipal principal,
            Long saleId,
            Long itemId) {

        PosTransaction transaction =
                getEditableSale(principal, saleId);

        PosTransactionItem item =
                findItem(transaction, itemId);

        transaction.getItems().remove(item);

        recalculateTransaction(transaction);

        transactionRepository.save(transaction);

        return toResponse(transaction);
    }

    @Transactional(readOnly = true)
    public PosSaleResponse getCart(
            PosUserPrincipal principal,
            Long saleId) {

        PosTransaction transaction =
                transactionRepository.findById(saleId)
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "POS sale not found"
                                )
                        );

        verifyOwnership(principal, transaction);

        storeContextService.resolveContext(
                principal,
                transaction.getStoreId()
        );

        return toResponse(transaction);
    }

    private PosTransaction getEditableSale(
            PosUserPrincipal principal,
            Long saleId) {

        PosTransaction transaction =
                transactionRepository.findByIdForUpdate(saleId)
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "POS sale not found"
                                )
                        );

        verifyOwnership(principal, transaction);

        storeContextService.resolveContext(
                principal,
                transaction.getStoreId()
        );

        if (!"DRAFT".equals(transaction.getTransactionStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only draft POS carts can be modified"
            );
        }

        return transaction;
    }

    private void verifyOwnership(
            PosUserPrincipal principal,
            PosTransaction transaction) {

        if (principal == null
                || !principal.getEmployeeAccountId()
                .equals(transaction.getEmployeeAccountId())) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "This POS cart belongs to another employee"
            );
        }
    }

    private PosTransactionItem findItem(
            PosTransaction transaction,
            Long itemId) {

        return transaction.getItems().stream()
                .filter(item -> item.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "POS cart item not found"
                        )
                );
    }

    private void recalculateItem(PosTransactionItem item) {

        BigDecimal quantity = item.getQuantity();

        BigDecimal unitPrice =
                money(item.getUnitPriceInclusive());

        BigDecimal gross =
                money(unitPrice.multiply(quantity));

        BigDecimal discount =
                money(item.getDiscountAmount());

        if (discount.compareTo(gross) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Discount cannot exceed item gross amount"
            );
        }

        BigDecimal net =
                money(gross.subtract(discount));

        BigDecimal gstRate =
                item.getGstRate() == null
                        ? BigDecimal.ZERO
                        : item.getGstRate();

        BigDecimal taxable;
        BigDecimal tax;

        if (gstRate.signum() == 0) {

            taxable = net;
            tax = ZERO;

        } else {

            taxable = money(
                    net.multiply(new BigDecimal("100"))
                            .divide(
                                    new BigDecimal("100")
                                            .add(gstRate),
                                    2,
                                    RoundingMode.HALF_UP
                            )
            );

            tax = money(net.subtract(taxable));
        }

        BigDecimal cgst =
                money(tax.divide(
                        new BigDecimal("2"),
                        2,
                        RoundingMode.HALF_UP
                ));

        BigDecimal sgst =
                money(tax.subtract(cgst));

        item.setGrossAmountInclusive(gross);
        item.setNetAmountInclusive(net);
        item.setTaxableAmount(taxable);
        item.setTaxAmount(tax);
        item.setCgstAmount(cgst);
        item.setSgstAmount(sgst);
        item.setIgstAmount(ZERO);
        item.setLineTotal(net);
    }

    private void recalculateTransaction(
            PosTransaction transaction) {

        BigDecimal subtotal = ZERO;
        BigDecimal discount = ZERO;
        BigDecimal taxable = ZERO;
        BigDecimal tax = ZERO;
        BigDecimal cgst = ZERO;
        BigDecimal sgst = ZERO;
        BigDecimal igst = ZERO;
        BigDecimal total = ZERO;

        for (PosTransactionItem item : transaction.getItems()) {

            subtotal = subtotal.add(
                    item.getGrossAmountInclusive()
            );

            discount = discount.add(
                    item.getDiscountAmount()
            );

            taxable = taxable.add(
                    item.getTaxableAmount()
            );

            tax = tax.add(
                    item.getTaxAmount()
            );

            cgst = cgst.add(
                    item.getCgstAmount()
            );

            sgst = sgst.add(
                    item.getSgstAmount()
            );

            igst = igst.add(
                    item.getIgstAmount()
            );

            total = total.add(
                    item.getLineTotal()
            );
        }

        transaction.setSubtotal(money(subtotal));
        transaction.setDiscountAmount(money(discount));
        transaction.setTaxableAmount(money(taxable));
        transaction.setTaxAmount(money(tax));
        transaction.setCgstAmount(money(cgst));
        transaction.setSgstAmount(money(sgst));
        transaction.setIgstAmount(money(igst));
        transaction.setTotalAmount(money(total));
    }

    private BigDecimal money(BigDecimal value) {

        return value == null
                ? ZERO
                : value.setScale(
                MONEY_SCALE,
                RoundingMode.HALF_UP
        );
    }

    private PosSaleResponse toResponse(
            PosTransaction transaction) {

        List<PosSaleItemResponse> items =
                transaction.getItems().stream()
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
                        ))
                        .toList();

        return new PosSaleResponse(
                transaction.getId(),
                transaction.getPosTransactionNumber(),
                transaction.getStoreId(),
                transaction.getEmployeeAccountId(),
                transaction.getTransactionStatus(),
                transaction.getPaymentStatus(),
                transaction.getInventoryDeductionStatus(),
                transaction.getSubtotal(),
                transaction.getDiscountAmount(),
                transaction.getTaxableAmount(),
                transaction.getTaxAmount(),
                transaction.getCgstAmount(),
                transaction.getSgstAmount(),
                transaction.getIgstAmount(),
                transaction.getTotalAmount(),
                transaction.getCreatedAt(),
                items
        );
    }
}