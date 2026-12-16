package com.orderservice.service;

import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * Resolves Indian GST state codes for intra-state/inter-state classification.
 * Store GSTIN is used as the authoritative seller registration state when present.
 */
@Component
public class GstPlaceOfSupplyResolver {

    private static final Map<String, String> STATE_CODES = Map.ofEntries(
            Map.entry("JAMMU AND KASHMIR", "01"),
            Map.entry("HIMACHAL PRADESH", "02"),
            Map.entry("PUNJAB", "03"),
            Map.entry("CHANDIGARH", "04"),
            Map.entry("UTTARAKHAND", "05"),
            Map.entry("HARYANA", "06"),
            Map.entry("DELHI", "07"),
            Map.entry("RAJASTHAN", "08"),
            Map.entry("UTTAR PRADESH", "09"),
            Map.entry("BIHAR", "10"),
            Map.entry("SIKKIM", "11"),
            Map.entry("ARUNACHAL PRADESH", "12"),
            Map.entry("NAGALAND", "13"),
            Map.entry("MANIPUR", "14"),
            Map.entry("MIZORAM", "15"),
            Map.entry("TRIPURA", "16"),
            Map.entry("MEGHALAYA", "17"),
            Map.entry("ASSAM", "18"),
            Map.entry("WEST BENGAL", "19"),
            Map.entry("JHARKHAND", "20"),
            Map.entry("ODISHA", "21"),
            Map.entry("CHHATTISGARH", "22"),
            Map.entry("MADHYA PRADESH", "23"),
            Map.entry("GUJARAT", "24"),
            Map.entry("DAMAN AND DIU", "25"),
            Map.entry("DADRA AND NAGAR HAVELI AND DAMAN AND DIU", "26"),
            Map.entry("MAHARASHTRA", "27"),
            Map.entry("ANDHRA PRADESH", "37"),
            Map.entry("KARNATAKA", "29"),
            Map.entry("GOA", "30"),
            Map.entry("LAKSHADWEEP", "31"),
            Map.entry("KERALA", "32"),
            Map.entry("TAMIL NADU", "33"),
            Map.entry("PUDUCHERRY", "34"),
            Map.entry("ANDAMAN AND NICOBAR ISLANDS", "35"),
            Map.entry("TELANGANA", "36"),
            Map.entry("LADAKH", "38"),
            Map.entry("OTHER TERRITORY", "97"),
            Map.entry("OTHER COUNTRY", "96")
    );

    public boolean isIntraState(
            String sellerState,
            String sellerGstin,
            String deliveryState) {

        String sellerCode = resolveSellerCode(sellerState, sellerGstin);
        String buyerCode = resolveStateCode(deliveryState, "delivery");

        return sellerCode.equals(buyerCode);
    }

    private String resolveSellerCode(String state, String gstin) {
        String stateCodeFromName = resolveStateCode(state, "store");

        if (gstin == null || gstin.isBlank()) {
            return stateCodeFromName;
        }

        String normalizedGstin = gstin.trim().toUpperCase();
        if (!normalizedGstin.matches(
                "^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$")) {
            throw new IllegalArgumentException(
                    "The fulfillment store GSTIN is invalid; GST cannot be calculated."
            );
        }

        String gstinStateCode = normalizedGstin.substring(0, 2);
        if (!gstinStateCode.equals(stateCodeFromName)) {
            throw new IllegalArgumentException(
                    "The fulfillment store state does not match its GSTIN state code."
            );
        }
        return gstinStateCode;
    }

    private String resolveStateCode(String state, String description) {
        if (state == null || state.isBlank()) {
            throw new IllegalArgumentException(
                    "The " + description + " state is required to calculate GST."
            );
        }

        String normalized = state.trim()
                .toUpperCase()
                .replaceAll("[^A-Z]", " ")
                .replaceAll("\\s+", " ");

        if ("AP".equals(normalized)) normalized = "ANDHRA PRADESH";
        if ("TS".equals(normalized)) normalized = "TELANGANA";
        if ("TN".equals(normalized)) normalized = "TAMIL NADU";
        if ("KA".equals(normalized)) normalized = "KARNATAKA";
        if ("ORISSA".equals(normalized)) normalized = "ODISHA";
        if ("PONDICHERRY".equals(normalized)) normalized = "PUDUCHERRY";
        if ("UTTARANCHAL".equals(normalized)) normalized = "UTTARAKHAND";
        if ("JAMMU KASHMIR".equals(normalized)) normalized = "JAMMU AND KASHMIR";
        if ("ANDAMAN NICOBAR ISLANDS".equals(normalized)) {
            normalized = "ANDAMAN AND NICOBAR ISLANDS";
        }

        String code = STATE_CODES.get(normalized);
        if (code == null) {
            throw new IllegalArgumentException(
                    "Unable to identify the GST state code for " + description
                            + " state: " + state
            );
        }
        return code;
    }
}
