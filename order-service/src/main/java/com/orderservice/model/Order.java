
package com.orderservice.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    // =========================================================
    // CUSTOMER DELIVERY ADDRESS SNAPSHOT
    // =========================================================

    // User Service address ID. No cross-service foreign key.
    @Column(name = "delivery_address_id")
    private Long deliveryAddressId;

    @Column(name = "delivery_address_label", length = 30)
    private String deliveryAddressLabel;

    @Column(name = "delivery_recipient_name", length = 100)
    private String deliveryRecipientName;

    @Column(name = "delivery_mobile", length = 10)
    private String deliveryMobile;

    @Column(name = "delivery_house_flat", length = 100)
    private String deliveryHouseFlat;

    @Column(name = "delivery_street_area", length = 150)
    private String deliveryStreetArea;

    @Column(name = "delivery_city", length = 100)
    private String deliveryCity;

    @Column(name = "delivery_state", length = 100)
    private String deliveryState;

    @Column(name = "delivery_pincode", length = 6)
    private String deliveryPincode;

    @Column(name = "delivery_landmark", length = 150)
    private String deliveryLandmark;


    // =========================================================
    // DELIVERY COORDINATES
    // =========================================================

    @Column(
            name = "delivery_latitude",
            precision = 10,
            scale = 7
    )
    private BigDecimal deliveryLatitude;

    @Column(
            name = "delivery_longitude",
            precision = 10,
            scale = 7
    )
    private BigDecimal deliveryLongitude;


    // =========================================================
    // STORE FULFILLMENT DETAILS
    // =========================================================

    // Store selected to fulfill this online order.
    // This is an ID from Store Service, not a JPA relationship.
    @Column(name = "fulfillment_store_id")
    private Long fulfillmentStoreId;

    // Store details captured at order placement time.
    @Column(name = "store_code_snapshot", length = 30)
    private String storeCodeSnapshot;

    @Column(name = "store_name_snapshot", length = 150)
    private String storeNameSnapshot;

    @Column(name = "store_address_snapshot", length = 500)
    private String storeAddressSnapshot;

    // Seller tax identity and state captured from the selected store.
    @Column(name = "store_state_snapshot", length = 100)
    private String storeStateSnapshot;

    @Column(name = "store_gstin_snapshot", length = 20)
    private String storeGstinSnapshot;

    // Distance between customer delivery location and selected store.
    @Column(
            name = "store_distance_km",
            precision = 8,
            scale = 2
    )
    private BigDecimal storeDistanceKm;


    // =========================================================
    // INVENTORY RESERVATION DETAILS
    // =========================================================

    // Reservation ID returned by Inventory Service.
    // No cross-service foreign key.
    @Column(name = "reservation_id")
    private Long reservationId;

    // RESERVED, COMMITTED, RELEASED or EXPIRED.
    @Column(name = "reservation_status", length = 20)
    private String reservationStatus;

    // Unique order-submission key for idempotency.
    // Database unique index already exists.
    @Column(name = "idempotency_key", length = 120)
    private String idempotencyKey;


    // =========================================================
    // ORDER ITEMS
    // =========================================================

    /*
     * One Order can contain multiple OrderItems.
     */
    @OneToMany(
            mappedBy = "order",
            cascade = CascadeType.ALL,
            orphanRemoval = true,
            fetch = FetchType.LAZY
    )
    private List<OrderItem> items = new ArrayList<>();

    // Product subtotal and delivery fee are stored separately.
    // totalAmount is the final payable amount, including delivery.
    @Column(name = "delivery_fee", nullable = false, precision = 12, scale = 2)
    private BigDecimal deliveryFee = BigDecimal.ZERO;


    // =========================================================
    // ORDER AMOUNT AND DATES
    // =========================================================

    @Column(name = "total_amount", nullable = false)
    private Double totalAmount;

    @Column(name = "order_date", nullable = false)
    private LocalDateTime orderDate;

    // Time of the most recent payment-processing attempt.
    // Null means no attempt has been recorded yet.
    @Column(name = "last_payment_attempt_at")
    private LocalDateTime lastPaymentAttemptAt;


    // =========================================================
    // ORDER AND PAYMENT STATUS
    // =========================================================

    @Column(name = "order_status", nullable = false, length = 30)
    private String orderStatus;

    @Column(name = "payment_status", nullable = false, length = 30)
    private String paymentStatus;

    @Column(name = "payment_method", length = 20)
    private String paymentMethod;

    /*
     * Indicates whether inventory has been successfully
     * committed for all items in the order.
     */
    @Column(name = "stock_updated", nullable = false)
    private Boolean stockUpdated = false;


    // =========================================================
    // ORDER ITEM RELATIONSHIP HELPERS
    // =========================================================

    /*
     * Helper method to maintain both sides
     * of the Order <-> OrderItem relationship.
     */
    public void addItem(OrderItem item) {

        items.add(item);
        item.setOrder(this);
    }

    /*
     * Helper method to remove an item safely.
     */
    public void removeItem(OrderItem item) {

        items.remove(item);
        item.setOrder(null);
    }
}
