package com.employeeauth.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.employeeauth.model.EmployeeAccount;
import com.employeeauth.model.EmployeeRole;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;

class EmployeeJwtServiceTests {

    private static final String ISSUER =
            "http://localhost:8090";

    private static final String AUDIENCE =
            "quickmart-employee";

    private static final long EXPIRATION_SECONDS = 900;

    private static final String EMPLOYEE_SECRET =
            "EmployeeAuth-Test-Secret-Only-For-Unit-Tests-2026";

    private static final String DIFFERENT_SECRET =
            "Different-Employee-Auth-Test-Secret-For-HS256-2026";

    private EmployeeJwtService jwtService;

    @BeforeEach
    void setUp() {
        jwtService = new EmployeeJwtService(
                EMPLOYEE_SECRET,
                ISSUER,
                AUDIENCE,
                EXPIRATION_SECONDS
        );
    }

    @Test
    void shouldGenerateAndValidateEmployeeToken() {

        EmployeeAccount account = createEmployeeAccount();

        String token = jwtService.generateToken(account);

        Claims claims = jwtService.parseAndValidate(token);

        assertEquals(ISSUER, claims.getIssuer());
        assertEquals(true, claims.getAudience().contains(AUDIENCE));
        assertEquals("emp1.cpp@quickmart.com", claims.getSubject());
        assertEquals(
                8L,
                ((Number) claims.get("employeeAccountId")).longValue()
        );
        assertEquals("STORE_EMPLOYEE", claims.get("role"));
        assertEquals(EXPIRATION_SECONDS, jwtService.getExpirationSeconds());
    }

    @Test
    void shouldRejectTokenSignedWithDifferentSecret() {

        EmployeeJwtService otherService = new EmployeeJwtService(
                DIFFERENT_SECRET,
                ISSUER,
                AUDIENCE,
                EXPIRATION_SECONDS
        );

        String token = otherService.generateToken(createEmployeeAccount());

        assertThrows(
                JwtException.class,
                () -> jwtService.parseAndValidate(token)
        );
    }

    @Test
    void shouldRejectTokenWithWrongAudience() {

        EmployeeJwtService wrongAudienceService =
                new EmployeeJwtService(
                        EMPLOYEE_SECRET,
                        ISSUER,
                        "quickmart-customer",
                        EXPIRATION_SECONDS
                );

        String token = jwtService.generateToken(createEmployeeAccount());

        assertThrows(
                JwtException.class,
                () -> wrongAudienceService.parseAndValidate(token)
        );
    }

    @Test
    void shouldRejectTokenWithWrongIssuer() {

        EmployeeJwtService wrongIssuerService =
                new EmployeeJwtService(
                        EMPLOYEE_SECRET,
                        "http://localhost:8085",
                        AUDIENCE,
                        EXPIRATION_SECONDS
                );

        String token = jwtService.generateToken(createEmployeeAccount());

        assertThrows(
                JwtException.class,
                () -> wrongIssuerService.parseAndValidate(token)
        );
    }

    @Test
    void shouldRejectExpiredToken() {

        Date now = new Date();
        Date expiredDate = new Date(now.getTime() - 60_000L);

        String expiredToken = Jwts.builder()
                .setIssuer(ISSUER)
                .setAudience(AUDIENCE)
                .setSubject("emp1.cpp@quickmart.com")
                .claim("employeeAccountId", 8L)
                .claim("role", "STORE_EMPLOYEE")
                .setIssuedAt(new Date(now.getTime() - 120_000L))
                .setExpiration(expiredDate)
                .signWith(
                        io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                                EMPLOYEE_SECRET.getBytes(StandardCharsets.UTF_8)
                        ),
                        SignatureAlgorithm.HS256
                )
                .compact();

        assertThrows(
                JwtException.class,
                () -> jwtService.parseAndValidate(expiredToken)
        );
    }

    @Test
    void shouldRejectSecretShorterThanHs256Minimum() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new EmployeeJwtService(
                        "too-short-secret",
                        ISSUER,
                        AUDIENCE,
                        EXPIRATION_SECONDS
                )
        );
    }

    private EmployeeAccount createEmployeeAccount() {

        EmployeeAccount account = new EmployeeAccount();

        account.setId(8L);
        account.setName("EMP CPP-1");
        account.setEmail("emp1.cpp@quickmart.com");
        account.setRole(EmployeeRole.STORE_EMPLOYEE);

        return account;
    }
}
