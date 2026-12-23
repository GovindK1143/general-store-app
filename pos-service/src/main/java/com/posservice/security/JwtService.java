package com.posservice.security;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Set;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;

@Service
public class JwtService {

    private final SecretKey signingKey;
    private final String issuer;
    private final String audience;

    private static final Set<String> SUPPORTED_ROLES = Set.of(
            "ADMIN",
            "STORE_MANAGER",
            "STORE_EMPLOYEE"
    );

    public JwtService(
            @Value("${employee-auth.jwt.secret}") String secret,
            @Value("${employee-auth.jwt.issuer}") String issuer,
            @Value("${employee-auth.jwt.audience}") String audience) {

        if (secret == null || secret.isBlank()
                || secret.getBytes(StandardCharsets.UTF_8).length < 32) {

            throw new IllegalArgumentException(
                    "Employee JWT HS256 secret must contain at least 32 bytes"
            );
        }

        if (issuer == null || issuer.isBlank()
                || audience == null || audience.isBlank()) {

            throw new IllegalArgumentException(
                    "Employee JWT issuer and audience must be configured"
            );
        }

        this.signingKey = Keys.hmacShaKeyFor(
                secret.getBytes(StandardCharsets.UTF_8)
        );

        this.issuer = issuer;
        this.audience = audience;
    }

    public Claims extractAllClaims(String token) {

        Jws<Claims> parsed = Jwts.parserBuilder()
                .setSigningKey(signingKey)
                .requireIssuer(issuer)
                .requireAudience(audience)
                .build()
                .parseClaimsJws(token);

        if (!SignatureAlgorithm.HS256.getValue()
                .equals(parsed.getHeader().getAlgorithm())) {

            throw new IllegalArgumentException(
                    "Only HS256 employee JWTs are accepted"
            );
        }

        return parsed.getBody();
    }

    public PosUserPrincipal extractPrincipal(String token) {

        Claims claims = extractAllClaims(token);

        String email = claims.getSubject();

        Number accountId = claims.get(
                "employeeAccountId",
                Number.class
        );

        String role = claims.get(
                "role",
                String.class
        );

        Date expiration = claims.getExpiration();

        if (email == null || email.isBlank()
                || accountId == null
                || accountId.longValue() <= 0
                || role == null
                || !SUPPORTED_ROLES.contains(role)
                || expiration == null
                || !expiration.after(new Date())) {

            throw new IllegalArgumentException(
                    "Invalid employee JWT claims"
            );
        }

        return new PosUserPrincipal(
                accountId.longValue(),
                email,
                role
        );
    }
}