package com.employeeauth.service;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;

import com.employeeauth.exception.InvalidEmployeeCredentialsException;
import com.employeeauth.model.EmployeeAccount;
import com.employeeauth.model.EmployeeAccountStatus;
import com.employeeauth.model.EmployeeRefreshToken;
import com.employeeauth.model.EmployeeRole;
import com.employeeauth.repository.EmployeeAccountRepository;
import com.employeeauth.repository.EmployeeRefreshTokenRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.cloud.bootstrap.enabled=false",
        "spring.cloud.config.import-check.enabled=false",
        "spring.config.import=",

        "spring.datasource.url=jdbc:h2:mem:employeeauth-transaction;DB_CLOSE_DELAY=-1;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",

        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.jpa.open-in-view=false",

        "eureka.client.enabled=false",

        "employee-auth.jwt.issuer=http://localhost:8090",
        "employee-auth.jwt.audience=quickmart-employee",
        "employee-auth.jwt.access-token-expiration-seconds=900",
        "employee-auth.jwt.refresh-token-expiration-seconds=604800",
        "employee-auth.jwt.secret=EmployeeAuth-Transaction-Test-Secret-Only-2026"
})
class EmployeeAuthTransactionTests {

    private static final String RAW_REFRESH_TOKEN =
            "inactive-employee-refresh-token";

    @Autowired
    private EmployeeAuthService employeeAuthService;

    @Autowired
    private EmployeeAccountRepository accountRepository;

    @Autowired
    private EmployeeRefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Long refreshTokenId;

    @BeforeEach
    void setUp() {

        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);

        refreshTokenId = transactionTemplate.execute(status -> {

            EmployeeAccount account = new EmployeeAccount();

            account.setName("Inactive Test Employee");
            account.setEmail("inactive.transaction@quickmart.com");
            account.setPassword("$2a$encoded-password");
            account.setRole(EmployeeRole.STORE_EMPLOYEE);
            account.setAccountStatus(EmployeeAccountStatus.INACTIVE);

            accountRepository.saveAndFlush(account);

            EmployeeRefreshToken refreshToken =
                    new EmployeeRefreshToken();

            refreshToken.setEmployeeAccountId(account.getId());
            refreshToken.setTokenHash(hashToken(RAW_REFRESH_TOKEN));
            refreshToken.setExpiresAt(
                    LocalDateTime.now().plusDays(7)
            );

            refreshTokenRepository.saveAndFlush(refreshToken);

            return refreshToken.getId();
        });

        assertNotNull(refreshTokenId);
    }

    @Test
    void inactiveEmployeeRefreshShouldCommitTokenRevocation() {

        // No outer test transaction is active here.
        // EmployeeAuthService.refresh() starts its own transaction.

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.refresh(RAW_REFRESH_TOKEN)
        );

        // Read after the service transaction has completed.
        // This verifies the database state, not merely the Java object.
        EmployeeRefreshToken storedToken =
                refreshTokenRepository.findById(refreshTokenId)
                        .orElseThrow();

        assertTrue(
                storedToken.isRevoked(),
                "Refresh token revocation should be committed"
        );

        assertNotNull(
                storedToken.getRevokedAt(),
                "Revoked timestamp should be persisted"
        );
    }

    private String hashToken(String rawToken) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    rawToken.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "Unable to hash test refresh token",
                    exception
            );
        }
    }
}
