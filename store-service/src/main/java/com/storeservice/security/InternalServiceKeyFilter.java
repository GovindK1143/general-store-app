
package com.storeservice.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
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

    private static final String INTERNAL_PATH =
            "/internal/stores/";

    private final byte[] expectedKey;

    public InternalServiceKeyFilter(
            @Value("${quickmart.security.internal.inventory-service-key}")
            String configuredKey) {

        if (configuredKey == null || configuredKey.isBlank()) {
            throw new IllegalStateException(
                    "Inventory internal service credential is not configured"
            );
        }

        this.expectedKey = configuredKey.getBytes(
                StandardCharsets.UTF_8
        );
    }

    @Override
    protected boolean shouldNotFilter(
            HttpServletRequest request) {

        String path = request.getServletPath();

        return !(
                path.equals("/internal/stores")
                        || path.startsWith(INTERNAL_PATH)
        );
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {

        String suppliedKey = request.getHeader(
                SERVICE_KEY_HEADER
        );

        if (suppliedKey == null
                || suppliedKey.isBlank()
                || !MessageDigest.isEqual(
                expectedKey,
                suppliedKey.getBytes(StandardCharsets.UTF_8)
        )) {

            SecurityContextHolder.clearContext();

            response.setStatus(
                    HttpServletResponse.SC_UNAUTHORIZED
            );

            response.setContentType(
                    MediaType.APPLICATION_JSON_VALUE
            );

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
                        "inventory-service",
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_INVENTORY_SERVICE"
                                )
                        )
                );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);

        filterChain.doFilter(request, response);
    }
}
