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
    public Map<String, Object> placeOrder(
            CreateOrderRequest request,
            String authorization) {

        if (authorization == null || authorization.isBlank()
                || !authorization.startsWith("Bearer ")) {

            throw new CartException(
                    "Customer authentication token is missing",
                    HttpStatus.UNAUTHORIZED
            );
        }

        log.info("Calling Order Service with customer authorization");

        return orderServiceClient.placeOrder(
                request,
                authorization
        );
    }

    public Map<String, Object> orderServiceFallback(
            CreateOrderRequest request,
            String authorization,
            Exception exception) {

        if (exception instanceof FeignException feignException) {

            int statusCode = feignException.status();

            if (statusCode == 400
                    || statusCode == 401
                    || statusCode == 403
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
                "Order Service unavailable during checkout. Reason: {}",
                exception.getMessage(),
                exception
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
