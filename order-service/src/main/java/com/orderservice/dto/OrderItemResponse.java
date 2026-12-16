package com.orderservice.dto;

import java.math.BigDecimal;

import com.orderservice.model.OrderItem;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderItemResponse {

    private Long itemId;
    private Long productId;
    private String productName;
    private Integer quantity;
    private Double unitPrice;
    private Double subtotal;

    private String skuSnapshot;
    private String unitSnapshot;
    private BigDecimal mrpSnapshot;
    private String hsnCodeSnapshot;
    private BigDecimal gstRateSnapshot;
    private BigDecimal discountAmountInclusive;
    private BigDecimal taxableAmount;
    private BigDecimal taxAmount;
    private BigDecimal cgstAmount;
    private BigDecimal sgstAmount;
    private BigDecimal igstAmount;

    public static OrderItemResponse fromOrderItem(OrderItem item) {
        return new OrderItemResponse(
                item.getId(),
                item.getProductId(),
                item.getProductName(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.getSubtotal(),
                item.getSkuSnapshot(),
                item.getUnitSnapshot(),
                item.getMrpSnapshot(),
                item.getHsnCodeSnapshot(),
                item.getGstRateSnapshot(),
                item.getDiscountAmountInclusive(),
                item.getTaxableAmount(),
                item.getTaxAmount(),
                item.getCgstAmount(),
                item.getSgstAmount(),
                item.getIgstAmount()
        );
    }
}
