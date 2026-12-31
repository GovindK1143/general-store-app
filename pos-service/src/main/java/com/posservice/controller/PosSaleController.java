package com.posservice.controller;

import com.posservice.dto.AddPosSaleItemRequest;
import com.posservice.dto.CheckoutPosSaleRequest;
import com.posservice.dto.CreatePosSaleRequest;
import com.posservice.dto.PosCheckoutResponse;
import com.posservice.dto.PosReceiptResponse;
import com.posservice.dto.PosSaleResponse;
import com.posservice.dto.UpdatePosSaleItemRequest;
import com.posservice.security.PosUserPrincipal;
import com.posservice.service.PosCartService;
import com.posservice.service.PosCheckoutService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/pos/sales")
@RequiredArgsConstructor
@org.springframework.security.access.prepost.PreAuthorize("hasRole('STORE_EMPLOYEE')")
public class PosSaleController {

    private final PosCartService posCartService;
    private final PosCheckoutService posCheckoutService;

    @PostMapping
    public ResponseEntity<PosSaleResponse> createCart(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @Valid @RequestBody CreatePosSaleRequest request) {

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(posCartService.createCart(principal, request.storeId()));
    }

    @GetMapping("/{saleId}")
    public ResponseEntity<PosSaleResponse> getCart(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @PathVariable Long saleId) {

        return ResponseEntity.ok(posCartService.getCart(principal, saleId));
    }

    @PostMapping("/{saleId}/items")
    public ResponseEntity<PosSaleResponse> addItem(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @PathVariable Long saleId,
            @Valid @RequestBody AddPosSaleItemRequest request) {

        return ResponseEntity.ok(
                posCartService.addItem(principal, saleId, request));
    }

    @PutMapping("/{saleId}/items/{itemId}")
    public ResponseEntity<PosSaleResponse> updateItem(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @PathVariable Long saleId,
            @PathVariable Long itemId,
            @Valid @RequestBody UpdatePosSaleItemRequest request) {

        return ResponseEntity.ok(
                posCartService.updateItem(principal, saleId, itemId, request));
    }

    @DeleteMapping("/{saleId}/items/{itemId}")
    public ResponseEntity<PosSaleResponse> removeItem(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @PathVariable Long saleId,
            @PathVariable Long itemId) {

        return ResponseEntity.ok(
                posCartService.removeItem(principal, saleId, itemId));
    }

    @PostMapping("/{saleId}/checkout")
    public ResponseEntity<PosCheckoutResponse> checkout(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @PathVariable Long saleId,
            @Valid @RequestBody CheckoutPosSaleRequest request) {

        PosCheckoutResponse response =
                posCheckoutService.checkout(principal, saleId, request);

        return ResponseEntity.status(
                response.completed()
                        ? HttpStatus.OK
                        : HttpStatus.ACCEPTED
        ).body(response);
    }

    @GetMapping("/{saleId}/receipt")
    public ResponseEntity<PosReceiptResponse> getReceipt(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @PathVariable Long saleId) {

        return ResponseEntity.ok(
                posCheckoutService.getReceipt(principal, saleId));
    }
}