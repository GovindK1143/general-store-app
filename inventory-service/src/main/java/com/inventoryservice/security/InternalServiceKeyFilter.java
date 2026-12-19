package com.inventoryservice.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class InternalServiceKeyFilter extends OncePerRequestFilter {

    public static final String SERVICE_KEY_HEADER =
            "X-QuickMart-Service-Key";

    private static final String INTERNAL_PATH = "/internal/inventory/";
    private static final String POS_PATH = "/internal/inventory/pos-sales/";

    private final byte[] orderServiceKey;
    private final byte[] posServiceKey;

    public InternalServiceKeyFilter(
            @Value("${quickmart.security.internal.order-service-key}") String orderKey,
            @Value("${quickmart.security.internal.pos-service-key}") String posKey) {
        if (orderKey == null || orderKey.isBlank() || posKey == null || posKey.isBlank()) {
            throw new IllegalStateException("Internal service credentials are not configured");
        }
        this.orderServiceKey = orderKey.getBytes(StandardCharsets.UTF_8);
        this.posServiceKey = posKey.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getServletPath().startsWith(INTERNAL_PATH);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {

        String suppliedKey = request.getHeader(SERVICE_KEY_HEADER);
        boolean posRequest = request.getServletPath().startsWith(POS_PATH);
        byte[] expectedKey = posRequest ? posServiceKey : orderServiceKey;

        if (suppliedKey == null || suppliedKey.isBlank()
                || !MessageDigest.isEqual(expectedKey, suppliedKey.getBytes(StandardCharsets.UTF_8))) {

            SecurityContextHolder.clearContext();

            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");

            response.getWriter().write("""
                    {
                        "success": false,
                        "message": "Valid internal service authentication required"
                    }
                    """);
            return;
        }

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        posRequest ? "pos-service" : "order-service",
                        null,
                        List.of(new SimpleGrantedAuthority(
                                posRequest ? "ROLE_POS_SERVICE" : "ROLE_ORDER_SERVICE"
                        ))
                );

        SecurityContextHolder.getContext().setAuthentication(authentication);
        filterChain.doFilter(request, response);
    }
}