package com.employeeauth.security;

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
public class InternalStoreServiceKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-QuickMart-Service-Key";

    private final byte[] expectedKey;

    public InternalStoreServiceKeyFilter(
            @Value("${quickmart.security.internal.store-service-key}")
            String configuredKey) {

        if (configuredKey == null || configuredKey.isBlank()) {
            throw new IllegalStateException(
                    "Store Service internal key is not configured"
            );
        }

        this.expectedKey = configuredKey.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {

        return !request.getServletPath()
                .startsWith("/internal/employee-accounts");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {

        String suppliedKey = request.getHeader(HEADER);

        boolean valid = suppliedKey != null
                && MessageDigest.isEqual(
                expectedKey,
                suppliedKey.getBytes(StandardCharsets.UTF_8)
        );

        if (!valid) {

            SecurityContextHolder.clearContext();

            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);

            response.getWriter().write(
                    "{\"success\":false,"
                            + "\"message\":\"Internal service authentication required\"}"
            );

            return;
        }

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        "store-service",
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_STORE_SERVICE"
                                )
                        )
                );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);

        filterChain.doFilter(request, response);
    }
}
