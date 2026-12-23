package com.employeeauth.security;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.employeeauth.model.EmployeeAccount;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;

@Service
public class EmployeeJwtService {

    private final SecretKey signingKey;
    private final String issuer;
    private final String audience;
    private final long expirationSeconds;

    public EmployeeJwtService(
            @Value("${employee-auth.jwt.secret}") String secret,
            @Value("${employee-auth.jwt.issuer}") String issuer,
            @Value("${employee-auth.jwt.audience}") String audience,
            @Value("${employee-auth.jwt.access-token-expiration-seconds}")
            long expirationSeconds) {

        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException(
                    "Employee JWT secret must be configured"
            );
        }

        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);

        if (secretBytes.length < 32) {
            throw new IllegalArgumentException(
                    "Employee JWT HS256 secret must contain at least 32 bytes"
            );
        }

        if (issuer == null || issuer.isBlank()) {
            throw new IllegalArgumentException(
                    "Employee JWT issuer must be configured"
            );
        }

        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException(
                    "Employee JWT audience must be configured"
            );
        }

        if (expirationSeconds <= 0) {
            throw new IllegalArgumentException(
                    "Employee JWT access-token expiration must be positive"
            );
        }

        this.signingKey = Keys.hmacShaKeyFor(secretBytes);
        this.issuer = issuer;
        this.audience = audience;
        this.expirationSeconds = expirationSeconds;
    }

    public String generateToken(EmployeeAccount account) {

        Date now = new Date();

        Date expiry = new Date(
                now.getTime() + expirationSeconds * 1000L
        );

        return Jwts.builder()
                .setIssuer(issuer)
                .setAudience(audience)
                .setSubject(account.getEmail())
                .claim("employeeAccountId", account.getId())
                .claim("role", account.getRole().name())
                .setIssuedAt(now)
                .setExpiration(expiry)
                .signWith(signingKey, SignatureAlgorithm.HS256)
                .compact();
    }

    public Claims parseAndValidate(String token) {

        Jws<Claims> parsed = Jwts.parserBuilder()
                .setSigningKey(signingKey)
                .requireIssuer(issuer)
                .requireAudience(audience)
                .build()
                .parseClaimsJws(token);

        if (!SignatureAlgorithm.HS256.getValue().equals(
                parsed.getHeader().getAlgorithm())) {
            throw new IllegalArgumentException("Only HS256 employee JWTs are accepted");
        }

        return parsed.getBody();
    }

    public long getExpirationSeconds() {
        return expirationSeconds;
    }
}
