package com.posservice.dto;

public record PosCheckoutResponse(
        String message,
        boolean completed,
        PosSaleResponse sale,
        PosInvoiceResponse invoice
) {
}