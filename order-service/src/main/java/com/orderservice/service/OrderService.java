package com.orderservice.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.orderservice.client.InventoryServiceClient;
import com.orderservice.client.PaymentServiceClient;
import com.orderservice.client.ProductServiceClient;
import com.orderservice.client.StoreServiceClient;
import com.orderservice.client.UserServiceClient;
import com.orderservice.dto.*;
import com.orderservice.exception.InvalidOrderException;
import com.orderservice.exception.OrderNotFoundException;
import com.orderservice.model.Order;
import com.orderservice.model.OrderItem;
import com.orderservice.repository.OrderRepository;

import feign.FeignException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class OrderService {

//    private static final String PAYMENT_SERVICE_CB =
//            "paymentServiceCB";

    private static final String ORDER_PENDING =
            "PENDING";

    private static final String ORDER_CONFIRMED =
            "CONFIRMED";

    private static final String ORDER_CANCELLED =
            "CANCELLED";

    private static final String PAYMENT_PENDING =
            "PENDING";

    private static final String PAYMENT_SUCCESS =
            "SUCCESS";

    private static final String PAYMENT_FAILED =
            "FAILED";

    private static final BigDecimal FREE_DELIVERY_THRESHOLD =
            new BigDecimal("500.00");

    private static final BigDecimal STANDARD_DELIVERY_FEE =
            new BigDecimal("30.00");

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentServiceClient paymentServiceClient;

    @Autowired
    private PaymentProcessingService paymentProcessingService;

    @Autowired
    private ProductServiceClient productServiceClient;

    @Autowired
    private StoreServiceClient storeServiceClient;

    @Autowired
    private UserServiceClient userServiceClient;

    @Autowired
    private InventoryServiceClient inventoryServiceClient;

    @Autowired
    private OnlineStoreSelectionService onlineStoreSelectionService;

    @Autowired
    private GstCalculationService gstCalculationService;

    @Autowired
    private GstPlaceOfSupplyResolver gstPlaceOfSupplyResolver;

    @Value("${quickmart.security.internal.inventory-service-key}")
    private String inventoryServiceKey;


    // =========================================================
    // GET ALL ORDERS
    // =========================================================

    @Transactional(readOnly = true)
    public List<OrderResponse> getAllOrders() {

        log.info("Fetching all orders");

        return orderRepository.findAll()
                .stream()
                .map(OrderResponse::fromOrder)
                .toList();
    }


    // =========================================================
    // GET USER ORDERS
    // =========================================================

    @Cacheable(
            value = "userOrders",
            key = "'user:' + #userId",
            unless = "#result == null"
    )
    @Transactional(readOnly = true)
    public List<OrderResponse> getOrdersByUserId(Long userId) {

        if (userId == null) {
            throw new InvalidOrderException(
                    "User ID is required"
            );
        }

        log.info("Fetching orders for User ID: {}", userId);

        return orderRepository
                .findByUserIdOrderByOrderDateDesc(userId)
                .stream()
                .map(OrderResponse::fromOrder)
                .toList();
    }

    // =========================================================
    // GET ORDER DETAILS BY ORDER ID
    // =========================================================

    @Transactional(readOnly = true)
    public OrderResponse getOrderById(Long orderId, Long userId, boolean admin) {

        if (orderId == null || orderId <= 0) {
            throw new InvalidOrderException("A valid order ID is required");
        }

        Order order;

        if (admin) {
            order = orderRepository.findById(orderId)
                    .orElseThrow(() -> new OrderNotFoundException(
                            "Order not found with ID: " + orderId
                    ));
        } else {
            if (userId == null) {
                throw new InvalidOrderException(
                        "Authenticated customer ID is required"
                );
            }

            order = orderRepository.findByIdAndUserId(orderId, userId)
                    .orElseThrow(() -> new OrderNotFoundException(
                            "Order not found with ID: " + orderId
                    ));
        }

        return OrderResponse.fromOrder(order);
    }

    private CustomerAddressResponse getSelectedAddress(Long addressId) {

        if (addressId == null || addressId <= 0) {
            throw new InvalidOrderException(
                    "A valid delivery address ID is required"
            );
        }

        final List<CustomerAddressResponse> addresses;

        try {
            addresses = userServiceClient.getMyAddresses();

        } catch (FeignException exception) {

            log.error(
                    "Unable to validate delivery address through User Service. "
                            + "addressId={}, status={}",
                    addressId,
                    exception.status()
            );

            if (exception.status() == 401) {
                throw new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Unable to authenticate with User Service",
                        exception
                );
            }

            if (exception.status() == 403) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Access denied while validating delivery address",
                        exception
                );
            }

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Unable to validate the delivery address. Please try again.",
                    exception
            );
        }

        if (addresses == null) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "User Service returned no address information"
            );
        }

        return addresses.stream()
                .filter(address ->
                        address != null && addressId.equals(address.id())
                )
                .findFirst()
                .orElseThrow(() -> new InvalidOrderException(
                        "The selected delivery address does not belong to "
                                + "your account or no longer exists"
                ));
    }


    // =========================================================
    // PLACE MULTI-PRODUCT ORDER
    // =========================================================

    @CacheEvict(
            value = "userOrders",
            key = "'user:' + #userId"
    )
    @Transactional
    public OrderResponse placeOrder(
            CreateOrderRequest request,
            Long userId) {

        if (userId == null) {
            throw new InvalidOrderException(
                    "Authenticated user ID is missing"
            );
        }

        if (request == null
                || request.getItems() == null
                || request.getItems().isEmpty()) {

            throw new InvalidOrderException(
                    "Order must contain at least one item"
            );
        }

        // Validate the customer's selected fulfillment store.
        if (request.getStoreId() == null || request.getStoreId() <= 0) {
            throw new InvalidOrderException(
                    "A valid store ID is required"
            );
        }


        // ---------------------------------------------------------
        // VALIDATE ORDER ITEMS AND DUPLICATE PRODUCTS
        // ---------------------------------------------------------

        Set<Long> productIds = new HashSet<>();

        for (OrderItemRequest itemRequest : request.getItems()) {

            if (itemRequest == null) {
                throw new InvalidOrderException(
                        "Order item is required"
                );
            }

            if (itemRequest.getProductId() == null) {
                throw new InvalidOrderException(
                        "Product ID is required"
                );
            }

            if (itemRequest.getQuantity() == null
                    || itemRequest.getQuantity() <= 0) {

                throw new InvalidOrderException(
                        "Quantity must be greater than zero"
                );
            }

            if (!productIds.add(itemRequest.getProductId())) {
                throw new InvalidOrderException(
                        "Duplicate product ID in order: "
                                + itemRequest.getProductId()
                );
            }
        }

        // Validate that the selected address belongs to the
        // authenticated customer through User Service.
        CustomerAddressResponse selectedAddress =
                getSelectedAddress(request.getAddressId());


        // ---------------------------------------------------------
        // CHECK FOR AN EXISTING MATCHING PENDING ORDER
        // ---------------------------------------------------------

        Order existingPendingOrder =
                findMatchingPendingOrder(
                        userId,
                        request.getItems(),
                        selectedAddress.id(),
                        request.getStoreId()
                );


        if (existingPendingOrder != null) {

            // Lock and reload the matching order before retrying.
            Order lockedExistingOrder = orderRepository
                    .findByIdAndUserIdForUpdate(
                            existingPendingOrder.getId(),
                            userId
                    )
                    .orElse(null);

            if (lockedExistingOrder != null) {

                // Recheck the latest status after acquiring the lock.
                if (ORDER_PENDING.equalsIgnoreCase(
                        lockedExistingOrder.getOrderStatus())
                        && PAYMENT_PENDING.equalsIgnoreCase(
                        lockedExistingOrder.getPaymentStatus())) {

                    log.warn(
                            "Matching pending order found. Retrying payment " +
                                    "using the existing order. orderId={}, userId={}",
                            lockedExistingOrder.getId(),
                            userId
                    );

                    return processPaymentAndUpdateOrder(
                            lockedExistingOrder
                    );
                }

                // Another request may have updated the order while we waited.
                log.info(
                        "Matching order was updated by another request. " +
                                "Returning the latest order state. orderId={}",
                        lockedExistingOrder.getId()
                );

                return OrderResponse.fromOrder(lockedExistingOrder);
            }
        }

        log.info(
                "Creating order. userId={}, itemCount={}",
                userId,
                request.getItems().size()
        );


        // ---------------------------------------------------------
        // CREATE NEW ORDER
        // ---------------------------------------------------------

        Order order = new Order();

        order.setUserId(userId);

        // Preserve the customer's selected store.
        order.setFulfillmentStoreId(request.getStoreId());
        // Preserve delivery details independently of the saved
        // address, which the customer may edit later.
        order.setDeliveryAddressId(selectedAddress.id());
        order.setDeliveryAddressLabel(selectedAddress.label());
        order.setDeliveryRecipientName(selectedAddress.recipientName());
        order.setDeliveryMobile(selectedAddress.mobile());
        order.setDeliveryHouseFlat(selectedAddress.houseFlat());
        order.setDeliveryStreetArea(selectedAddress.streetArea());
        order.setDeliveryCity(selectedAddress.city());
        order.setDeliveryState(selectedAddress.state());
        order.setDeliveryPincode(selectedAddress.pincode());
        order.setDeliveryLandmark(selectedAddress.landmark());
        // Preserve the customer's actual delivery coordinates.
        order.setDeliveryLatitude(selectedAddress.latitude());
        order.setDeliveryLongitude(selectedAddress.longitude());
        order.setOrderDate(LocalDateTime.now());
        order.setPaymentMethod(request.getPaymentMethod());
        order.setOrderStatus(ORDER_PENDING);
        order.setPaymentStatus(PAYMENT_PENDING);
        order.setStockUpdated(false);
        order.setItems(new ArrayList<>());

        BigDecimal totalAmount = BigDecimal.ZERO.setScale(2);


        // ---------------------------------------------------------
        // VALIDATE PRODUCTS AND CREATE ORDER ITEMS
        // ---------------------------------------------------------

        for (OrderItemRequest itemRequest : request.getItems()) {

            log.info(
                    "Validating product. productId={}, quantity={}",
                    itemRequest.getProductId(),
                    itemRequest.getQuantity()
            );


            // Fetch the product from Product Service.
            ProductResponse product =
                    productServiceClient.getProductById(
                            itemRequest.getProductId()
                    );


            if (product == null) {
                throw new InvalidOrderException(
                        "Product not found with ID: "
                                + itemRequest.getProductId()
                );
            }


            // Validate product availability.
            if (!Boolean.TRUE.equals(product.getActive())) {
                throw new InvalidOrderException(
                        "Product is currently unavailable: "
                                + product.getName()
                );
            }

            if (product.getSellingPrice() == null
                    || product.getSellingPrice() < 0) {
                throw new InvalidOrderException(
                        "Product selling price is not available or invalid: "
                                + product.getName()
                );
            }

            if (!Boolean.TRUE.equals(product.getSellingPriceIncludesGst())) {
                throw new InvalidOrderException(
                        "Product price must be GST-inclusive: "
                                + product.getName()
                );
            }

            if (product.getGstRate() == null
                    || product.getGstRate().signum() < 0
                    || product.getGstRate().compareTo(new BigDecimal("100")) > 0) {
                throw new InvalidOrderException(
                        "GST rate is not configured correctly for product: "
                                + product.getName()
                                + ". Ask the administrator to configure its verified GST rate."
                );
            }

            BigDecimal unitPriceInclusive =
                    BigDecimal.valueOf(product.getSellingPrice())
                            .setScale(2, java.math.RoundingMode.HALF_UP);

            BigDecimal grossSubtotal = unitPriceInclusive
                    .multiply(BigDecimal.valueOf(itemRequest.getQuantity()))
                    .setScale(2, java.math.RoundingMode.HALF_UP);

            // Capture product and tax identity now; the selected store is
            // known only after inventory reservation and determines tax type.
            OrderItem orderItem = new OrderItem();
            orderItem.setProductId(product.getId());
            orderItem.setProductName(product.getName());
            orderItem.setQuantity(itemRequest.getQuantity());
            orderItem.setUnitPrice(unitPriceInclusive.doubleValue());
            orderItem.setSubtotal(grossSubtotal.doubleValue());
            orderItem.setSkuSnapshot(product.getSku());
            orderItem.setUnitSnapshot(product.getUnit());
            orderItem.setMrpSnapshot(product.getMrp() == null
                    ? null
                    : BigDecimal.valueOf(product.getMrp())
                            .setScale(2, java.math.RoundingMode.HALF_UP));
            orderItem.setHsnCodeSnapshot(product.getHsnCode());
            orderItem.setGstRateSnapshot(product.getGstRate());
            orderItem.setDiscountAmountInclusive(BigDecimal.ZERO.setScale(2));

            order.addItem(orderItem);
            totalAmount = totalAmount.add(grossSubtotal);
        }

        // ---------------------------------------------------------
        // SET DELIVERY FEE AND INITIAL ORDER TOTAL
        // ---------------------------------------------------------

        BigDecimal deliveryFee = totalAmount.compareTo(FREE_DELIVERY_THRESHOLD) < 0
                ? STANDARD_DELIVERY_FEE
                : BigDecimal.ZERO.setScale(2);

        order.setDeliveryFee(deliveryFee);

        // Initial total includes products and delivery.
        // GST calculation below will recalculate product tax snapshots
        // and preserve this delivery fee.
        order.setTotalAmount(
                totalAmount.add(deliveryFee).doubleValue()
        );


        // ---------------------------------------------------------
        // SAVE ORDER AND ORDER ITEMS
        // ---------------------------------------------------------

        Order savedOrder = orderRepository.saveAndFlush(order);

        log.info(
                "Order created successfully. " +
                        "orderId={}, userId={}, totalAmount={}",
                savedOrder.getId(),
                userId,
                totalAmount
        );

        // ---------------------------------------------------------
        // PROCESS PAYMENT
        // ---------------------------------------------------------

        return processPaymentAndUpdateOrder(savedOrder);
    }


    // =========================================================
    // APPLY GST AFTER INVENTORY SELECTS THE FULFILLING STORE
    // =========================================================

    private void applyGstCalculation(Order order) {

        // Older pending orders may already have a reservation but predate
        // the seller state/GSTIN snapshot columns. Recover the current store
        // identity from Store Service once, then persist it on the order.
        if ((order.getStoreStateSnapshot() == null
                || order.getStoreStateSnapshot().isBlank())
                && order.getFulfillmentStoreId() != null) {
            List<OnlineStoreResponse> eligibleStores =
                    storeServiceClient.getOnlineEligibleStores();

            OnlineStoreResponse selectedStore = eligibleStores == null
                    ? null
                    : eligibleStores.stream()
                            .filter(store -> store != null
                                    && order.getFulfillmentStoreId().equals(store.id()))
                            .findFirst()
                            .orElse(null);

            if (selectedStore != null) {
                order.setStoreStateSnapshot(selectedStore.state());
                order.setStoreGstinSnapshot(selectedStore.gstin());
                order.setStoreNameSnapshot(selectedStore.storeName());
                orderRepository.save(order);
            }
        }

        if (order.getStoreStateSnapshot() == null
                || order.getStoreStateSnapshot().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The selected store has no state configured. GST cannot be calculated."
            );
        }

        if (order.getDeliveryState() == null
                || order.getDeliveryState().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The delivery address has no state configured. GST cannot be calculated."
            );
        }

        final boolean intraState;
        try {
            intraState = gstPlaceOfSupplyResolver.isIntraState(
                    order.getStoreStateSnapshot(),
                    order.getStoreGstinSnapshot(),
                    order.getDeliveryState()
            );
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    exception.getMessage(),
                    exception
            );
        }

        BigDecimal orderTotal = BigDecimal.ZERO.setScale(2);

        for (OrderItem item : order.getItems()) {
            // Backward compatibility for an older pending order that predates
            // the GST snapshots. Capture the currently configured rate once.
            if (item.getGstRateSnapshot() == null) {
                ProductResponse product =
                        productServiceClient.getProductById(item.getProductId());

                if (product == null || product.getGstRate() == null
                        || !Boolean.TRUE.equals(product.getSellingPriceIncludesGst())) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "GST configuration is missing for product "
                                    + item.getProductId()
                                    + ". Configure its GST rate before retrying payment."
                    );
                }

                item.setGstRateSnapshot(product.getGstRate());
                item.setSkuSnapshot(product.getSku());
                item.setUnitSnapshot(product.getUnit());
                item.setHsnCodeSnapshot(product.getHsnCode());
                if (item.getMrpSnapshot() == null && product.getMrp() != null) {
                    item.setMrpSnapshot(BigDecimal.valueOf(product.getMrp())
                            .setScale(2, java.math.RoundingMode.HALF_UP));
                }
            }

            BigDecimal unitPrice = BigDecimal.valueOf(item.getUnitPrice())
                    .setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal discount = item.getDiscountAmountInclusive() == null
                    ? BigDecimal.ZERO.setScale(2)
                    : item.getDiscountAmountInclusive();

            GstCalculationService.LineCalculation calculation =
                    gstCalculationService.calculateInclusive(
                            unitPrice,
                            item.getQuantity(),
                            discount,
                            item.getGstRateSnapshot(),
                            intraState
                    );

            item.setDiscountAmountInclusive(calculation.discountAmountInclusive());
            item.setTaxableAmount(calculation.taxableAmount());
            item.setTaxAmount(calculation.taxAmount());
            item.setCgstAmount(calculation.cgstAmount());
            item.setSgstAmount(calculation.sgstAmount());
            item.setIgstAmount(calculation.igstAmount());
            item.setSubtotal(calculation.lineTotalInclusive().doubleValue());

            orderTotal = orderTotal.add(calculation.lineTotalInclusive());
        }

        BigDecimal deliveryFee = order.getDeliveryFee() == null
                ? BigDecimal.ZERO.setScale(2)
                : order.getDeliveryFee();

        BigDecimal finalOrderTotal = orderTotal
                .add(deliveryFee)
                .setScale(2, java.math.RoundingMode.HALF_UP);

        order.setTotalAmount(finalOrderTotal.doubleValue());

        log.info(
                "GST calculated for order. orderId={}, storeState={}, deliveryState={}, intraState={}, total={}",
                order.getId(),
                order.getStoreStateSnapshot(),
                order.getDeliveryState(),
                intraState,
                order.getTotalAmount()
        );

        orderRepository.save(order);
    }


    // =========================================================
    // CREATE INVENTORY RESERVATION AT THE NEAREST ELIGIBLE STORE
    // =========================================================

    private void createInventoryReservation(Order order) {

        List<OnlineStoreSelectionService.StoreCandidate> candidates;

        try {

            candidates = onlineStoreSelectionService.findEligibleStores(
                    order.getDeliveryLatitude(),
                    order.getDeliveryLongitude()
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage(),
                    exception
            );
        }

        // The customer-selected store must be present.
        Long selectedStoreId = order.getFulfillmentStoreId();

        if (selectedStoreId == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Selected fulfillment store is required."
            );
        }

        // Only allow the store explicitly selected by the customer.
        // findEligibleStores() has already applied active status,
        // online fulfilment and delivery-radius validation.
        candidates = candidates.stream()
                .filter(candidate ->
                        candidate.store() != null
                                && selectedStoreId.equals(candidate.store().id()))
                .toList();

        if (candidates.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The selected store cannot deliver to this address. "
                            + "Please select another eligible store."
            );
        }

        String idempotencyKey = order.getIdempotencyKey();

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            idempotencyKey = "ONLINE-ORDER-" + order.getId();
            order.setIdempotencyKey(idempotencyKey);
        }

        List<InventoryReservationItemRequest> reservationItems =
                order.getItems()
                        .stream()
                        .map(item -> new InventoryReservationItemRequest(
                                item.getProductId(),
                                BigDecimal.valueOf(item.getQuantity())
                        ))
                        .toList();

        for (OnlineStoreSelectionService.StoreCandidate candidate : candidates) {

            OnlineStoreResponse store = candidate.store();

            // Validate seller and destination tax states before making the
            // remote inventory reservation, avoiding a held reservation when
            // tax jurisdiction data is incomplete or inconsistent.
            try {
                gstPlaceOfSupplyResolver.isIntraState(
                        store.state(),
                        store.gstin(),
                        order.getDeliveryState()
                );
            } catch (IllegalArgumentException exception) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        exception.getMessage(),
                        exception
                );
            }

            InventoryReservationRequest reservationRequest =
                    new InventoryReservationRequest(
                            "ONLINE_ORDER",
                            order.getId(),
                            store.id(),
                            idempotencyKey,
                            reservationItems
                    );

            try {

                JsonNode response =
                        inventoryServiceClient.createOnlineOrderReservation(
                                reservationRequest,
                                inventoryServiceKey
                        );

                if (response == null
                        || response.path("id").asLong(0) <= 0) {

                    throw new ResponseStatusException(
                            HttpStatus.BAD_GATEWAY,
                            "Inventory Service returned an invalid reservation response."
                    );
                }

                String reservationStatus =
                        response.path("status").asText("");

                if (!"RESERVED".equalsIgnoreCase(reservationStatus)) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Inventory reservation was not successful. Status: "
                                    + reservationStatus
                    );
                }

                // Save the successful reservation and fulfillment store.
                order.setFulfillmentStoreId(store.id());
                order.setStoreCodeSnapshot(store.storeCode());
                order.setStoreNameSnapshot(store.storeName());
                order.setStoreAddressSnapshot(
                        buildStoreAddressSnapshot(store)
                );
                order.setStoreStateSnapshot(store.state());
                order.setStoreGstinSnapshot(store.gstin());
                order.setStoreDistanceKm(candidate.distanceKm());

                order.setReservationId(
                        response.path("id").asLong()
                );
                order.setReservationStatus(reservationStatus);
                order.setIdempotencyKey(idempotencyKey);

                orderRepository.save(order);

                log.info(
                        "Inventory reserved successfully. orderId={}, " +
                                "reservationId={}, storeId={}, distanceKm={}",
                        order.getId(),
                        order.getReservationId(),
                        store.id(),
                        candidate.distanceKm()
                );

                return;

            } catch (FeignException exception) {

                if (isStoreInventoryUnavailable(exception)) {

                    log.warn(
                            "Selected store cannot fulfil the complete order. " +
                                    "orderId={}, storeId={}, status={}",
                            order.getId(),
                            store.id(),
                            exception.status()
                    );

                    continue;
                }

                log.error(
                        "Inventory Service request failed. orderId={}, " +
                                "storeId={}, status={}",
                        order.getId(),
                        store.id(),
                        exception.status()
                );

                throw mapInventoryServiceException(exception);
            }
        }

        throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "The selected store does not have sufficient stock "
                        + "for all products in your cart. "
                        + "Please update your cart or select another store."
        );
    }


    // =========================================================
    // CHECK WHETHER THE STORE FAILED ONLY DUE TO STOCK
    // =========================================================

    private boolean isStoreInventoryUnavailable(FeignException exception) {

        if (exception == null) {
            return false;
        }

        String responseBody =
                exception.contentUTF8().toLowerCase(Locale.ROOT);

        return responseBody.contains("insufficient stock")
                || responseBody.contains("inventory record not found for store");
    }


    // =========================================================
    // MAP INVENTORY SERVICE ERRORS
    // =========================================================

    private ResponseStatusException mapInventoryServiceException(
            FeignException exception) {

        int status = exception.status();

        if (status == 401) {
            return new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Inventory Service rejected the internal service credentials.",
                    exception
            );
        }

        if (status == 403) {
            return new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Order Service is not authorized to access Inventory Service.",
                    exception
            );
        }

        if (status == 409) {
            return new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Inventory reservation conflict. Please try again.",
                    exception
            );
        }

        if (status == 404) {
            return new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "The inventory reservation or required resource was not found.",
                    exception
            );
        }

        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Inventory Service is currently unavailable. Please try again.",
                exception
        );
    }


    // =========================================================
    // BUILD STORE ADDRESS SNAPSHOT
    // =========================================================

    private String buildStoreAddressSnapshot(OnlineStoreResponse store) {

        return Stream.of(
                        store.addressLine1(),
                        store.addressLine2(),
                        store.city(),
                        store.state(),
                        store.pincode()
                )
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.joining(", "));
    }


    // =========================================================
    // ENSURE INVENTORY IS RESERVED BEFORE PAYMENT
    // =========================================================

    private void ensureInventoryReservationReady(Order order) {

        if (order.getReservationId() == null) {

            // New order or a legacy pending order without a reservation.
            createInventoryReservation(order);
            return;
        }

        String currentStatus = order.getReservationStatus();

        if ("COMMITTED".equalsIgnoreCase(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Inventory is already committed for this order. "
                            + "Payment must not be retried."
            );
        }

        if ("RELEASED".equalsIgnoreCase(currentStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Inventory reservation was released. "
                            + "This order cannot be paid again."
            );
        }

        try {

            JsonNode response =
                    inventoryServiceClient.renewOnlineOrderReservation(
                            order.getReservationId(),
                            inventoryServiceKey
                    );

            if (response == null
                    || response.path("id").asLong(0)
                    != order.getReservationId()) {

                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Inventory Service returned an invalid renewal response."
                );
            }

            String renewedStatus =
                    response.path("status").asText("");

            if (!"RESERVED".equalsIgnoreCase(renewedStatus)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Inventory reservation is not ready for payment. "
                                + "Current status: " + renewedStatus
                );
            }

            order.setReservationStatus(renewedStatus);
            orderRepository.save(order);

            log.info(
                    "Inventory reservation renewed before payment. " +
                            "orderId={}, reservationId={}",
                    order.getId(),
                    order.getReservationId()
            );

        } catch (FeignException exception) {

            log.error(
                    "Unable to renew inventory reservation. orderId={}, " +
                            "reservationId={}, status={}",
                    order.getId(),
                    order.getReservationId(),
                    exception.status()
            );

            throw mapInventoryServiceException(exception);
        }
    }

    // =========================================================
    // RETRY PAYMENT FOR AN EXISTING ORDER
    // =========================================================

    @CacheEvict(
            value = "userOrders",
            key = "'user:' + #userId"
    )
    @Transactional
    public OrderResponse retryPayment(
            Long orderId,
            Long userId) {

        // Validate order ID.
        if (orderId == null || orderId <= 0) {
            throw new InvalidOrderException(
                    "A valid order ID is required"
            );
        }

        // Validate authenticated customer.
        if (userId == null) {
            throw new InvalidOrderException(
                    "Authenticated user ID is missing"
            );
        }

        // Retrieve and lock the customer's order during payment retry.
        // This serializes concurrent retries for the same order.
        Order order = orderRepository
                .findByIdAndUserIdForUpdate(orderId, userId)
                .orElseThrow(() ->
                        new OrderNotFoundException(
                                "Order not found with ID: " + orderId
                        )
                );

        String paymentStatus = order.getPaymentStatus();
        String orderStatus = order.getOrderStatus();

        // Do not process payment again for an already completed order.
        if (PAYMENT_SUCCESS.equalsIgnoreCase(paymentStatus)
                && Boolean.TRUE.equals(order.getStockUpdated())) {

            log.info(
                    "Order is already completed. Retry not required. orderId={}",
                    orderId
            );

            return OrderResponse.fromOrder(order);
        }

        // Allow retry when payment is pending.
        boolean pendingOrder =
                PAYMENT_PENDING.equalsIgnoreCase(paymentStatus)
                        && ORDER_PENDING.equalsIgnoreCase(orderStatus);

        // Allow retry when the previous payment failed.
        boolean failedOrder =
                PAYMENT_FAILED.equalsIgnoreCase(paymentStatus)
                        && ORDER_CANCELLED.equalsIgnoreCase(orderStatus);

        if (!pendingOrder && !failedOrder) {
            throw new InvalidOrderException(
                    "This order is not eligible for payment retry. " +
                            "Current order status: " + orderStatus +
                            ", payment status: " + paymentStatus
            );
        }

        log.info(
                "Retrying payment for existing order. orderId={}, userId={}",
                orderId,
                userId
        );

        // Reuse the existing order and payment-processing logic.
        // Do not create a new order or new order items.
        return processPaymentAndUpdateOrder(order);
    }


    // =========================================================
    // AUTOMATIC RECOVERY OF A DUE PENDING PAYMENT
    // =========================================================

    @CacheEvict(
            value = "userOrders",
            allEntries = true
    )
    @Transactional
    public boolean retryPendingPaymentIfDue(
            Long orderId,
            LocalDateTime cutoff) {

        if (orderId == null || cutoff == null) {
            throw new IllegalArgumentException(
                    "Order ID and retry cutoff are required"
            );
        }

        // Lock and reload the latest order state.
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElse(null);

        if (order == null) {
            log.debug(
                    "Automatic payment recovery skipped: order not found. " +
                            "orderId={}",
                    orderId
            );
            return false;
        }

        // Recheck eligibility after acquiring the database lock.
        if (!ORDER_PENDING.equalsIgnoreCase(order.getOrderStatus())
                || !PAYMENT_PENDING.equalsIgnoreCase(
                order.getPaymentStatus())) {

            log.debug(
                    "Automatic payment recovery skipped: order is no longer " +
                            "pending. orderId={}, orderStatus={}, paymentStatus={}",
                    orderId,
                    order.getOrderStatus(),
                    order.getPaymentStatus()
            );

            return false;
        }

        LocalDateTime lastAttempt = order.getLastPaymentAttemptAt();

        // Exclude legacy orders and attempts that are not yet due.
        if (lastAttempt == null || !lastAttempt.isBefore(cutoff)) {
            return false;
        }

        log.info(
                "Starting automatic payment recovery. orderId={}, lastAttempt={}",
                orderId,
                lastAttempt
        );

        // Reuse the existing order and payment-processing path.
        processPaymentAndUpdateOrder(order);

        return true;
    }

    // =========================================================
    // FIND A MATCHING PENDING ORDER
    // =========================================================

    private Order findMatchingPendingOrder(
            Long userId,
            List<OrderItemRequest> requestedItems,
            Long requestedAddressId,
            Long requestedStoreId) {

        // Build a map of product ID -> requested quantity.
        Map<Long, Integer> requestedQuantities =
                new HashMap<>();

        for (OrderItemRequest item : requestedItems) {
            requestedQuantities.put(
                    item.getProductId(),
                    item.getQuantity()
            );
        }


        // Repository results are ordered newest first.
        List<Order> userOrders =
                orderRepository
                        .findByUserIdOrderByOrderDateDesc(userId);


        for (Order existingOrder : userOrders) {

            // Only retry orders whose order and payment are pending.
            if (!ORDER_PENDING.equalsIgnoreCase(
                    existingOrder.getOrderStatus())) {
                continue;
            }

            if (!PAYMENT_PENDING.equalsIgnoreCase(
                    existingOrder.getPaymentStatus())) {
                continue;
            }

            // Do not reuse an existing pending order if the
            // customer selected another delivery address.
            if (!Objects.equals(
                    existingOrder.getDeliveryAddressId(),
                    requestedAddressId)) {
                continue;
            }

            // Never reuse a pending order belonging to another store.
            if (!Objects.equals(
                    existingOrder.getFulfillmentStoreId(),
                    requestedStoreId)) {
                continue;
            }

            if (existingOrder.getItems() == null
                    || existingOrder.getItems().isEmpty()) {
                continue;
            }


            // Build a map of product ID -> previously ordered quantity.
            Map<Long, Integer> existingQuantities =
                    new HashMap<>();

            for (OrderItem existingItem :
                    existingOrder.getItems()) {

                existingQuantities.put(
                        existingItem.getProductId(),
                        existingItem.getQuantity()
                );
            }


            // Match only when both product IDs and quantities are equal.
            if (existingQuantities.equals(requestedQuantities)) {

                return existingOrder;
            }
        }

        return null;
    }


    // =========================================================
    // PROCESS PAYMENT AND UPDATE ORDER STATUS
    // =========================================================

    private OrderResponse processPaymentAndUpdateOrder(
            Order savedOrder) {

        // Inventory must be reserved or renewed before payment processing.
        // The selected fulfillment store determines the GST place of supply.
        ensureInventoryReservationReady(savedOrder);
        applyGstCalculation(savedOrder);

        // Record when this payment attempt begins.
        savedOrder.setLastPaymentAttemptAt(LocalDateTime.now());
        orderRepository.save(savedOrder);

        Map<String, Object> paymentResponse;

        try {

            paymentResponse =
                    paymentProcessingService.processPayment(savedOrder);

        } catch (Exception exception) {

            log.warn(
                    "Payment processing failed for orderId={}. " +
                            "Keeping payment PENDING. Reason: {}",
                    savedOrder.getId(),
                    exception.getMessage()
            );

            paymentResponse = new HashMap<>();

            paymentResponse.put(
                    "paymentStatus",
                    PAYMENT_PENDING
            );
        }


        // ---------------------------------------------------------
        // READ PAYMENT STATUS
        // ---------------------------------------------------------

        String paymentStatus =
                getStringValue(
                        paymentResponse,
                        "paymentStatus"
                );

        if (paymentStatus != null) {
            paymentStatus = paymentStatus.trim();
        }

        if (paymentStatus == null || paymentStatus.isEmpty()) {
            paymentStatus = PAYMENT_PENDING;
        }


        // ---------------------------------------------------------
        // PAYMENT SUCCESS
        // ---------------------------------------------------------

        if (PAYMENT_SUCCESS.equalsIgnoreCase(paymentStatus)) {

            savedOrder.setPaymentStatus(PAYMENT_SUCCESS);

            // Stock will be updated by the existing Kafka listener.
            savedOrder.setOrderStatus(ORDER_PENDING);
            savedOrder.setStockUpdated(false);

            orderRepository.save(savedOrder);

            log.info(
                    "Payment successful. Waiting for Kafka " +
                            "event to update stock. orderId={}",
                    savedOrder.getId()
            );


            // ---------------------------------------------------------
            // PAYMENT FAILED
            // ---------------------------------------------------------

        } else if (PAYMENT_FAILED.equalsIgnoreCase(paymentStatus)) {

            savedOrder.setPaymentStatus(PAYMENT_FAILED);
            savedOrder.setOrderStatus(ORDER_CANCELLED);
            savedOrder.setStockUpdated(false);

            orderRepository.save(savedOrder);

            log.warn(
                    "Payment failed. Order cancelled. orderId={}",
                    savedOrder.getId()
            );


            // ---------------------------------------------------------
            // PAYMENT PENDING
            // ---------------------------------------------------------

        } else {

            savedOrder.setPaymentStatus(PAYMENT_PENDING);
            savedOrder.setOrderStatus(ORDER_PENDING);
            savedOrder.setStockUpdated(false);

            orderRepository.save(savedOrder);

            log.info(
                    "Payment pending. orderId={}",
                    savedOrder.getId()
            );
        }


        return OrderResponse.fromOrder(savedOrder);
    }

    // =========================================================
    // GET ORDER STATUS
    // =========================================================

    public OrderStatusResponse getOrderStatus(
            Long orderId,
            Long userId,
            boolean admin) {

        Order order;

        if (admin) {

            order = orderRepository.findById(orderId)
                    .orElseThrow(() ->
                            new OrderNotFoundException(
                                    "Order not found with ID: "
                                            + orderId
                            )
                    );

        } else {

            order = orderRepository
                    .findByIdAndUserId(orderId, userId)
                    .orElseThrow(() ->
                            new OrderNotFoundException(
                                    "Order not found with ID: "
                                            + orderId
                            )
                    );
        }


        String transactionId = null;

        LocalDateTime paymentDate = null;

        String paymentStatus = order.getPaymentStatus();


        // ---------------------------------------------------------
        // GET LATEST PAYMENT INFORMATION
        // ---------------------------------------------------------

        try {

            Map<String, Object> payment =
                    paymentServiceClient.getPaymentByOrderId(
                            orderId
                    );

            if (payment != null && !payment.isEmpty()) {

                String servicePaymentStatus =
                        getStringValue(
                                payment,
                                "paymentStatus"
                        );

                if (servicePaymentStatus != null) {
                    paymentStatus = servicePaymentStatus;
                }

                transactionId =
                        getStringValue(
                                payment,
                                "transactionId"
                        );

                paymentDate =
                        getLocalDateTimeValue(
                                payment,
                                "paymentDate"
                        );
            }

        } catch (Exception exception) {

            log.warn(
                    "Unable to retrieve payment information " +
                            "for orderId={}: {}",
                    orderId,
                    exception.getMessage()
            );
        }


        OrderTaxTotals taxTotals = OrderTaxTotals.fromItems(order.getItems());

        return OrderStatusResponse.builder()
                .orderId(order.getId())
                .userId(order.getUserId())
                .items(
                        order.getItems()
                                .stream()
                                .map(OrderItemResponse::fromOrderItem)
                                .toList()
                )
                .totalAmount(order.getTotalAmount())
                .orderDate(order.getOrderDate())
                .orderStatus(order.getOrderStatus())
                .paymentStatus(paymentStatus)
                .transactionId(transactionId)
                .paymentDate(paymentDate)
                .totalTaxableAmount(taxTotals.taxableAmount())
                .totalTaxAmount(taxTotals.taxAmount())
                .cgstAmount(taxTotals.cgstAmount())
                .sgstAmount(taxTotals.sgstAmount())
                .igstAmount(taxTotals.igstAmount())
                .build();
    }


    // =========================================================
    // MAP VALUE HELPERS
    // =========================================================

    private String getStringValue(
            Map<String, Object> data,
            String key) {

        if (data == null) {
            return null;
        }

        Object value = data.get(key);

        return value != null
                ? value.toString()
                : null;
    }


    private LocalDateTime getLocalDateTimeValue(
            Map<String, Object> data,
            String key) {

        if (data == null) {
            return null;
        }

        Object value = data.get(key);

        if (value == null) {
            return null;
        }

        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime;
        }

        try {

            return LocalDateTime.parse(value.toString());

        } catch (Exception exception) {

            return null;
        }
    }
}
