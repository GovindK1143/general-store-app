
package com.inventoryservice.security;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@Service
public class JwtService {

    private static final Set<String> SUPPORTED_ROLES = Set.of(
            "ADMIN",
            "CUSTOMER",
            "STORE_MANAGER",
            "STORE_EMPLOYEE"
    );

    private final SecretKey signingKey;

    public JwtService(
            @Value("${jwt.secret}") String secret) {

        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException(
                    "JWT secret must not be empty"
            );
        }

        this.signingKey = Keys.hmacShaKeyFor(
                secret.getBytes(StandardCharsets.UTF_8)
        );
    }

    @Value("${employee-auth.jwt.secret:${QM_EMPLOYEE_JWT_SECRET:}}")
    private String employeeSecret;
    @Value("${employee-auth.jwt.issuer:http://localhost:8090}")
    private String issuer;
    @Value("${employee-auth.jwt.audience:quickmart-employee}")
    private String audience;

    private Claims extractAllClaims(String token) {
        if (employeeSecret != null && !employeeSecret.isBlank()) {
            try {
                var jwt = Jwts.parserBuilder()
                        .setSigningKey(Keys.hmacShaKeyFor(employeeSecret.getBytes(StandardCharsets.UTF_8)))
                        .requireIssuer(issuer).requireAudience(audience).build().parseClaimsJws(token);
                Claims employee = jwt.getBody();
                Number account = employee.get("employeeAccountId", Number.class);
                if ("HS256".equals(jwt.getHeader().getAlgorithm()) && account != null && account.longValue() > 0
                        && "ADMIN".equals(employee.get("role")) && employee.getExpiration() != null
                        && employee.getSubject() != null && !employee.getSubject().isBlank()) {
                    return employee;
                }
                throw new IllegalArgumentException("Administrator required");
            } catch (io.jsonwebtoken.JwtException ignored) {
                // A customer token must independently validate with the customer key and role.
            }
        }
        Claims customer = Jwts.parserBuilder()
                .setSigningKey(signingKey)
                .build()
                .parseClaimsJws(token)
                .getBody();
        if (!"CUSTOMER".equals(customer.get("role")) || customer.getExpiration()==null) {
            throw new IllegalArgumentException("Use employee sign-in for administration");
        }
        return customer;
    }

    public String extractEmail(String token) {
        return extractAllClaims(token).getSubject();
    }

    public Long extractUserId(String token) {

        Claims claims = extractAllClaims(token);
        Object userId = claims.get("ADMIN".equals(claims.get("role")) ? "employeeAccountId" : "userId");

        if (userId instanceof Number number) {
            return number.longValue();
        }

        if (userId instanceof String value) {
            return Long.valueOf(value);
        }

        return null;
    }

    public String extractRole(String token) {
        return extractAllClaims(token).get("role", String.class);
    }

    public boolean isTokenValid(String token) {

        try {
            Claims claims = extractAllClaims(token);

            String email = claims.getSubject();
            Long userId = extractUserId(token);
            String role = claims.get("role", String.class);

            return email != null
                    && !email.isBlank()
                    && userId != null
                    && userId > 0
                    && role != null
                    && SUPPORTED_ROLES.contains(role);

        } catch (JwtException | IllegalArgumentException exception) {
            return false;
        }
    }
}
