package com.productservice.config;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@Service
public class JwtService {

    @Value("${jwt.secret}")
    private String secretKey;

    public String extractUsername(String token) {
        return extractAllClaims(token).getSubject();
    }

    public String extractRole(String token) {
        return extractAllClaims(token).get("role", String.class);
    }

    public Long extractUserId(String token) {
        Number userId = extractAllClaims(token).get("userId", Number.class);

        return userId != null ? userId.longValue() : null;
    }

    public boolean validateToken(String token, String expectedUsername) {

        String username = extractUsername(token);

        return username.equals(expectedUsername)
                && !isTokenExpired(token);
    }

    private boolean isTokenExpired(String token) {

        return extractAllClaims(token)
                .getExpiration()
                .before(new Date());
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
                .setSigningKey(
                        Keys.hmacShaKeyFor(
                                secretKey.getBytes(StandardCharsets.UTF_8)
                        )
                )
                .build()
                .parseClaimsJws(token)
                .getBody();
        if (!"CUSTOMER".equals(customer.get("role")) || customer.getExpiration()==null) {
            throw new IllegalArgumentException("Use employee sign-in for administration");
        }
        return customer;
    }
}