package com.orderservice.config;

import com.orderservice.model.Order;
import com.orderservice.model.PaymentStatusMessage;
import com.orderservice.repository.OrderRepository;
import com.orderservice.service.InventoryReservationCommitService;
import com.orderservice.service.OrderCacheService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class PaymentStatusDltListener {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private InventoryReservationCommitService
            inventoryReservationCommitService;

    @Autowired
    private OrderCacheService orderCacheService;

    // =========================================================
    // DEAD LETTER PAYMENT STATUS RECOVERY
    // =========================================================

    @KafkaListener(
            topics = "payment.status.topic-dlt",
            groupId = "order-dlt-recovery-group",
            containerFactory = "dltKafkaListenerContainerFactory"
    )
    @Transactional
    public void handleDltPaymentStatus(PaymentStatusMessage message) {

        if (message == null) {
            throw new IllegalStateException(
                    "Received a null DLT payment status message"
            );
        }

        log.info(
                "Received payment status from DLT. " +
                        "orderId={}, status={}, transactionId={}",
                message.getOrderId(),
                message.getPaymentStatus(),
                message.getTransactionId()
        );

        if (message.getOrderId() == null) {

            log.warn("Ignoring DLT payment message without orderId");

            return;
        }

        // =========================================================
        // FIND ORDER
        // =========================================================

        Order order = orderRepository
                .findByIdForUpdate(message.getOrderId())
                .orElse(null);

        if (order == null) {

            log.error(
                    "Order not found for DLT message. orderId={}",
                    message.getOrderId()
            );

            throw new IllegalStateException(
                    "Order not found for DLT message. orderId="
                            + message.getOrderId()
            );
        }

        // =========================================================
        // PAYMENT SUCCESS RECOVERY
        // =========================================================

        if ("SUCCESS".equalsIgnoreCase(message.getPaymentStatus())) {

            if (Boolean.TRUE.equals(order.getStockUpdated())) {

                log.info(
                        "Inventory already committed. " +
                                "Skipping DLT recovery. orderId={}",
                        order.getId()
                );

                return;
            }

            log.info(
                    "Recovering inventory reservation commitment from DLT. " +
                            "orderId={}, reservationId={}",
                    order.getId(),
                    order.getReservationId()
            );

            // Use the same Inventory Service workflow as the normal
            // payment listener. Never deduct legacy Product Service stock.

            inventoryReservationCommitService.commitReservation(order);

            // Confirm only after Inventory Service reports COMMITTED.

            order.setPaymentStatus("SUCCESS");
            order.setReservationStatus("COMMITTED");
            order.setOrderStatus("CONFIRMED");
            order.setStockUpdated(true);

            orderRepository.save(order);

            orderCacheService.evictUserOrders(
                    order.getUserId()
            );

            log.info(
                    "DLT inventory recovery successful. " +
                            "orderId={}, orderStatus={}, paymentStatus={}, " +
                            "reservationStatus={}, stockUpdated={}",
                    order.getId(),
                    order.getOrderStatus(),
                    order.getPaymentStatus(),
                    order.getReservationStatus(),
                    order.getStockUpdated()
            );

        } else if ("FAILED".equalsIgnoreCase(message.getPaymentStatus())) {

            // =====================================================
            // PAYMENT FAILURE RECOVERY
            // =====================================================

            order.setPaymentStatus("FAILED");
            order.setOrderStatus("CANCELLED");

            orderRepository.save(order);

            orderCacheService.evictUserOrders(
                    order.getUserId()
            );

            log.info(
                    "DLT payment failure applied to order. orderId={}",
                    order.getId()
            );

        } else {

            log.warn(
                    "Ignoring unsupported DLT payment status. " +
                            "orderId={}, status={}",
                    order.getId(),
                    message.getPaymentStatus()
            );
        }
    }
}
