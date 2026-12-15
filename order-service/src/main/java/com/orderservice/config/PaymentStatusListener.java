package com.orderservice.config;

import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.orderservice.client.InventoryServiceClient;
import com.orderservice.model.Order;
import com.orderservice.model.PaymentStatusMessage;
import com.orderservice.repository.OrderRepository;
import com.orderservice.service.OrderCacheService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
    private InventoryServiceClient inventoryServiceClient;

    @Autowired
    private OrderCacheService orderCacheService;

    @Value("${quickmart.security.internal.inventory-service-key}")
    private String inventoryServiceKey;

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

        // PaymentProcessingService may already have persisted SUCCESS before
        // this Kafka event is consumed. Do not let an older FAILED/PENDING
        // event downgrade a successful payment.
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
        // PAYMENT SUCCESS: RENEW, THEN COMMIT INVENTORY RESERVATION
        // =========================================================

        if ("SUCCESS".equalsIgnoreCase(paymentStatus)) {

            try {
                commitInventoryReservation(order);

            } catch (Exception exception) {
                log.error(
                        "Inventory commitment failed for paid orderId={}. " +
                                "Order will not be confirmed; Kafka must retry " +
                                "or route the event to the DLT.",
                        order.getId(),
                        exception
                );

                // Do not swallow this exception. Spring Kafka must retry the
                // event. Inventory commit is idempotent, so a retry is safe
                // even if Inventory Service committed but this DB transaction
                // did not complete.
                throw new IllegalStateException(
                        "Unable to commit inventory for paid orderId="
                                + order.getId(),
                        exception
                );
            }

            // Only mark the order CONFIRMED after Inventory Service explicitly
            // reports COMMITTED.
            order.setPaymentStatus("SUCCESS");
            order.setReservationStatus("COMMITTED");
            order.setOrderStatus("CONFIRMED");
            order.setStockUpdated(true);

            // =========================================================
            // PAYMENT FAILED
            // =========================================================

        } else if ("FAILED".equalsIgnoreCase(paymentStatus)) {

            order.setPaymentStatus("FAILED");
            order.setOrderStatus("CANCELLED");
            order.setStockUpdated(false);

            // Do not release the reservation here. OrderService currently
            // permits a customer to retry a FAILED/CANCELLED order. The
            // reservation remains available for retry and Inventory Service's
            // expiry scheduler releases it after its TTL if no retry occurs.

            // =========================================================
            // PAYMENT PENDING / UNKNOWN STATUS
            // =========================================================

        } else {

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
    // RENEW AND COMMIT ONLINE ORDER INVENTORY RESERVATION
    // =========================================================

    private void commitInventoryReservation(Order order) {

        if (order.getReservationId() == null) {
            throw new IllegalStateException(
                    "Paid order has no inventory reservation. orderId="
                            + order.getId()
            );
        }

        Long reservationId = order.getReservationId();

        // Renew first. This extends a still-active reservation and attempts
        // to reactivate an EXPIRED reservation at the original store. If stock
        // is no longer available, Inventory Service rejects renewal and this
        // event is retried/routed to the DLT instead of confirming the order.
        JsonNode renewalResponse =
                inventoryServiceClient.renewOnlineOrderReservation(
                        reservationId,
                        inventoryServiceKey
                );

        validateReservationResponse(
                renewalResponse,
                reservationId,
                "renewal"
        );

        String renewalStatus =
                renewalResponse.path("status").asText("");

        if ("COMMITTED".equalsIgnoreCase(renewalStatus)) {
            log.info(
                    "Inventory reservation was already committed. " +
                            "orderId={}, reservationId={}",
                    order.getId(),
                    reservationId
            );
            return;
        }

        if (!"RESERVED".equalsIgnoreCase(renewalStatus)) {
            throw new IllegalStateException(
                    "Reservation cannot be committed after renewal. " +
                            "reservationId=" + reservationId +
                            ", status=" + renewalStatus
            );
        }

        JsonNode commitResponse =
                inventoryServiceClient.commitOnlineOrderReservation(
                        reservationId,
                        inventoryServiceKey
                );

        validateReservationResponse(
                commitResponse,
                reservationId,
                "commit"
        );

        String committedStatus =
                commitResponse.path("status").asText("");

        if (!"COMMITTED".equalsIgnoreCase(committedStatus)) {
            // Inventory Service may return EXPIRED if the reservation expires
            // between renewal and commit. Never confirm an order in that case.
            throw new IllegalStateException(
                    "Inventory Service did not commit the reservation. " +
                            "reservationId=" + reservationId +
                            ", status=" + committedStatus
            );
        }

        log.info(
                "Inventory reservation committed successfully. " +
                        "orderId={}, reservationId={}",
                order.getId(),
                reservationId
        );
    }

    // =========================================================
    // VALIDATE INVENTORY SERVICE RESPONSE
    // =========================================================

    private void validateReservationResponse(
            JsonNode response,
            Long expectedReservationId,
            String operation) {

        if (response == null
                || response.path("id").asLong(0) != expectedReservationId) {

            throw new IllegalStateException(
                    "Inventory Service returned an invalid reservation "
                            + operation + " response. reservationId="
                            + expectedReservationId
            );
        }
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
