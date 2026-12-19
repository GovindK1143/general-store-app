package com.cartservice.service;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.cartservice.client.OrderServiceClient;
import com.cartservice.dto.CreateOrderRequest;
import com.cartservice.exception.CartException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor
public class OrderCheckoutService {

    private static final String ORDER_SERVICE_CB = "orderServiceCB";

    private final OrderServiceClient orderServiceClient;

    private final ObjectMapper objectMapper;

    @CircuitBreaker(
            name = ORDER_SERVICE_CB,
            fallbackMethod = "orderServiceFallback"
    )
    public Map<String, Object> placeOrder(CreateOrderRequest request) {

        log.info("Calling Order Service from OrderCheckoutService");

        return orderServiceClient.placeOrder(request);
    }

    public Map<String, Object> orderServiceFallback(
            CreateOrderRequest request,
            Exception exception) {

        if (exception instanceof FeignException feignException) {

            int statusCode = feignException.status();

            // Preserve Order Service client-side validation errors.
            if (statusCode == 400
                    || statusCode == 404
                    || statusCode == 409) {

                String message = extractErrorMessage(
                        feignException.contentUTF8()
                );

                log.warn(
                        "Order Service rejected checkout. HTTP status: {}, message: {}",
                        statusCode,
                        message
                );

                throw new CartException(
                        message,
                        HttpStatus.valueOf(statusCode)
                );
            }
        }

        log.error(
                "Order Service unavailable during checkout. "
                        + "Circuit Breaker fallback triggered. Reason: {}",
                exception.getMessage()
        );

        throw new CartException(
                "Order Service is currently unavailable. Please try again later.",
                HttpStatus.SERVICE_UNAVAILABLE
        );
    }

    private String extractErrorMessage(String responseBody) {

        try {
            JsonNode root = objectMapper.readTree(responseBody);

            JsonNode messageNode = root.get("message");

            if (messageNode != null && !messageNode.isNull()) {
                return messageNode.asText();
            }

        } catch (Exception exception) {
            log.debug("Could not parse Order Service error response");
        }

        return "Order Service rejected the checkout request.";
    }
}
