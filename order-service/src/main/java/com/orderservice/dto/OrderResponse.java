package com.orderservice.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.orderservice.model.Order;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderResponse {

    private Long orderId;
    private Long userId;
    private List<OrderItemResponse> items;
    private Double totalAmount;
    private LocalDateTime orderDate;
    private String orderStatus;
    private String paymentStatus;

    // Delivery-address snapshot saved with this order.
    private Long deliveryAddressId;
    private String deliveryAddressLabel;
    private String deliveryRecipientName;
    private String deliveryMobile;
    private String deliveryHouseFlat;
    private String deliveryStreetArea;
    private String deliveryCity;
    private String deliveryState;
    private String deliveryPincode;
    private String deliveryLandmark;

    // Seller and GST summary snapshots.
    private String storeNameSnapshot;
    private String storeStateSnapshot;
    private String storeGstinSnapshot;
    private BigDecimal totalTaxableAmount;
    private BigDecimal totalTaxAmount;
    private BigDecimal cgstAmount;
    private BigDecimal sgstAmount;
    private BigDecimal igstAmount;

    private BigDecimal subtotal;
    private BigDecimal deliveryFee;

    public static OrderResponse fromOrder(Order order) {
        List<OrderItemResponse> itemResponses = order.getItems() == null
                ? List.of()
                : order.getItems().stream()
                        .map(OrderItemResponse::fromOrderItem)
                        .toList();

        OrderTaxTotals totals = OrderTaxTotals.fromItems(order.getItems());

        return OrderResponse.builder()
                .orderId(order.getId())
                .userId(order.getUserId())
                .items(itemResponses)
                .totalAmount(order.getTotalAmount())
                .orderDate(order.getOrderDate())
                .orderStatus(order.getOrderStatus())
                .paymentStatus(order.getPaymentStatus())
                .deliveryAddressId(order.getDeliveryAddressId())
                .deliveryAddressLabel(order.getDeliveryAddressLabel())
                .deliveryRecipientName(order.getDeliveryRecipientName())
                .deliveryMobile(order.getDeliveryMobile())
                .deliveryHouseFlat(order.getDeliveryHouseFlat())
                .deliveryStreetArea(order.getDeliveryStreetArea())
                .deliveryCity(order.getDeliveryCity())
                .deliveryState(order.getDeliveryState())
                .deliveryPincode(order.getDeliveryPincode())
                .deliveryLandmark(order.getDeliveryLandmark())
                .storeNameSnapshot(order.getStoreNameSnapshot())
                .storeStateSnapshot(order.getStoreStateSnapshot())
                .storeGstinSnapshot(order.getStoreGstinSnapshot())
                .totalTaxableAmount(totals.taxableAmount())
                .totalTaxAmount(totals.taxAmount())
                .cgstAmount(totals.cgstAmount())
                .sgstAmount(totals.sgstAmount())
                .igstAmount(totals.igstAmount())
                .subtotal(
                        BigDecimal.valueOf(order.getTotalAmount())
                                .subtract(
                                        order.getDeliveryFee() == null
                                                ? BigDecimal.ZERO
                                                : order.getDeliveryFee()
                                )
                                .setScale(2, java.math.RoundingMode.HALF_UP)
                )
                .deliveryFee(
                        order.getDeliveryFee() == null
                                ? BigDecimal.ZERO
                                : order.getDeliveryFee()
                )
                .build();
    }
}
