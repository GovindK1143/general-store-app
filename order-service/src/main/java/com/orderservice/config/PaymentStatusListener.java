package com.orderservice.config;

import java.util.Optional;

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
public class PaymentStatusListener {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private InventoryReservationCommitService
            inventoryReservationCommitService;

    @Autowired
    private OrderCacheService orderCacheService;

    private static final int MAX_RETRIES = 5;

    private static final long RETRY_DELAY_MS = 1000;

    // =========================================================
    // KAFKA PAYMENT STATUS LISTENER
    // =========================================================

    @KafkaListener(
            topics = "payment.status.topic",
            groupId = "order-group",
            containerFactory = "kafkaListenerContainerFactory"
    )
    @Transactional
    public void handlePaymentStatus(PaymentStatusMessage message) {

        if (message == null) {
            throw new IllegalStateException(
                    "Received a null payment status message"
            );
        }

        log.info(
                "Received payment status. orderId={}, status={}, transactionId={}",
                message.getOrderId(),
                message.getPaymentStatus(),
                message.getTransactionId()
        );

        // =========================================================
        // VALIDATE ORDER ID
        // =========================================================

        if (message.getOrderId() == null) {
            log.warn("Ignoring payment status message without orderId");
            return;
        }

        // =========================================================
        // FIND ORDER
        // =========================================================

        Order order = findOrderWithRetry(message.getOrderId());

        if (order == null) {

            log.error(
                    "Order still not found after {} retries. " +
                            "orderId={}. Kafka will retry the payment event.",
                    MAX_RETRIES,
                    message.getOrderId()
            );

            throw new IllegalStateException(
                    "Order not found after retries. orderId="
                            + message.getOrderId()
            );
        }

        String paymentStatus = message.getPaymentStatus();

        // =========================================================
        // IDEMPOTENCY / STALE EVENT CHECKS
        // =========================================================

        if (Boolean.TRUE.equals(order.getStockUpdated())) {

            log.info(
                    "Inventory is already committed for orderId={}. " +
                            "Skipping duplicate payment event.",
                    order.getId()
            );

            return;
        }

        if ("SUCCESS".equalsIgnoreCase(order.getPaymentStatus())
                && !"SUCCESS".equalsIgnoreCase(paymentStatus)) {

            log.warn(
                    "Ignoring stale payment event because the order already " +
                            "has successful payment. orderId={}, incomingStatus={}",
                    order.getId(),
                    paymentStatus
            );

            return;
        }

        // =========================================================
        // PAYMENT SUCCESS
        // RENEW AND COMMIT INVENTORY RESERVATION
        // =========================================================

        if ("SUCCESS".equalsIgnoreCase(paymentStatus)) {

            try {

                inventoryReservationCommitService.commitReservation(order);

            } catch (Exception exception) {

                log.error(
                        "Inventory commitment failed for paid orderId={}. " +
                                "Order will not be confirmed; Kafka must retry " +
                                "or route the event to the DLT.",
                        order.getId(),
                        exception
                );

                // Do not swallow this exception.
                // Kafka must retry or route the event to DLT.

                throw new IllegalStateException(
                        "Unable to commit inventory for paid orderId="
                                + order.getId(),
                        exception
                );
            }

            // Confirm only after Inventory Service reports COMMITTED.

            order.setPaymentStatus("SUCCESS");
            order.setReservationStatus("COMMITTED");
            order.setOrderStatus("CONFIRMED");
            order.setStockUpdated(true);

        } else if ("FAILED".equalsIgnoreCase(paymentStatus)) {

            // =====================================================
            // PAYMENT FAILED
            // =====================================================

            order.setPaymentStatus("FAILED");
            order.setOrderStatus("CANCELLED");
            order.setStockUpdated(false);

            // Keep reservation for payment retry.
            // Inventory Service expiry scheduler releases it
            // if no retry occurs before its TTL.

        } else {

            // =====================================================
            // PAYMENT PENDING / UNKNOWN STATUS
            // =====================================================

            order.setPaymentStatus("PENDING");
            order.setOrderStatus("PENDING");
        }

        // =========================================================
        // SAVE ORDER
        // =========================================================

        orderRepository.save(order);

        // =========================================================
        // EVICT REDIS USER ORDER CACHE
        // =========================================================

        orderCacheService.evictUserOrders(order.getUserId());

        log.info(
                "Order payment status updated successfully. " +
                        "orderId={}, orderStatus={}, paymentStatus={}, " +
                        "reservationStatus={}, stockUpdated={}",
                order.getId(),
                order.getOrderStatus(),
                order.getPaymentStatus(),
                order.getReservationStatus(),
                order.getStockUpdated()
        );
    }

    // =========================================================
    // FIND ORDER WITH RETRY
    // =========================================================

    private Order findOrderWithRetry(Long orderId) {

        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {

            Optional<Order> orderOptional =
                    orderRepository.findByIdForUpdate(orderId);

            if (orderOptional.isPresent()) {

                if (attempt > 1) {

                    log.info(
                            "Order found after retry. orderId={}, attempt={}",
                            orderId,
                            attempt
                    );
                }

                return orderOptional.get();
            }

            if (attempt < MAX_RETRIES) {

                log.warn(
                        "Order not found yet. orderId={}, attempt={}/{}. Retrying...",
                        orderId,
                        attempt,
                        MAX_RETRIES
                );

                try {

                    Thread.sleep(RETRY_DELAY_MS);

                } catch (InterruptedException exception) {

                    Thread.currentThread().interrupt();

                    log.error(
                            "Retry interrupted for orderId={}",
                            orderId
                    );

                    return null;
                }
            }
        }

        return null;
    }
}
