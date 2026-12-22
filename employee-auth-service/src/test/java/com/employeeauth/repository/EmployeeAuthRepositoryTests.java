package com.employeeauth.repository;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.Optional;

import com.employeeauth.model.EmployeeAccount;
import com.employeeauth.model.EmployeeAccountStatus;
import com.employeeauth.model.EmployeeRefreshToken;
import com.employeeauth.model.EmployeeRole;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.TestPropertySource;

@DataJpaTest
@TestPropertySource(properties = {
        "spring.cloud.config.enabled=false",
        "spring.cloud.bootstrap.enabled=false",
        "spring.cloud.config.import-check.enabled=false",
        "spring.config.import=",
        "spring.datasource.url=jdbc:h2:mem:employeeauth-repository;DB_CLOSE_DELAY=-1;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "eureka.client.enabled=false"
})
class EmployeeAuthRepositoryTests {

    @Autowired
    private EmployeeAccountRepository accountRepository;

    @Autowired
    private EmployeeRefreshTokenRepository refreshTokenRepository;

    @Test
    void shouldPersistAndFindEmployeeAccountByEmailIgnoringCase() {

        EmployeeAccount account = createAccount();

        accountRepository.saveAndFlush(account);

        Optional<EmployeeAccount> result =
                accountRepository.findByEmailIgnoreCase(
                        "EMPLOYEE@QUICKMART.COM"
                );

        assertTrue(result.isPresent());
        assertEquals("employee@quickmart.com", result.get().getEmail());
        assertEquals(EmployeeRole.STORE_EMPLOYEE, result.get().getRole());
        assertEquals(EmployeeAccountStatus.ACTIVE, result.get().getAccountStatus());
    }

    @Test
    void shouldCheckWhetherEmployeeEmailExistsIgnoringCase() {

        accountRepository.saveAndFlush(createAccount());

        assertTrue(
                accountRepository.existsByEmailIgnoreCase(
                        "EMPLOYEE@QUICKMART.COM"
                )
        );

        assertFalse(
                accountRepository.existsByEmailIgnoreCase(
                        "missing@quickmart.com"
                )
        );
    }

    @Test
    void shouldPersistAndFindRefreshTokenForUpdate() {

        EmployeeAccount account =
                accountRepository.saveAndFlush(createAccount());

        EmployeeRefreshToken token = new EmployeeRefreshToken();

        token.setEmployeeAccountId(account.getId());
        token.setTokenHash("a".repeat(64));
        token.setExpiresAt(LocalDateTime.now().plusDays(7));

        refreshTokenRepository.saveAndFlush(token);

        Optional<EmployeeRefreshToken> result =
                refreshTokenRepository.findByTokenHashForUpdate(
                        "a".repeat(64)
                );

        assertTrue(result.isPresent());
        assertEquals(account.getId(), result.get().getEmployeeAccountId());
        assertEquals("a".repeat(64), result.get().getTokenHash());
        assertFalse(result.get().isRevoked());
        assertFalse(result.get().isExpired());
    }

    @Test
    void shouldPersistRefreshTokenRevocation() {

        EmployeeAccount account =
                accountRepository.saveAndFlush(createAccount());

        EmployeeRefreshToken token = new EmployeeRefreshToken();

        token.setEmployeeAccountId(account.getId());
        token.setTokenHash("b".repeat(64));
        token.setExpiresAt(LocalDateTime.now().plusDays(7));

        refreshTokenRepository.saveAndFlush(token);

        token.setRevokedAt(LocalDateTime.now());

        refreshTokenRepository.saveAndFlush(token);

        EmployeeRefreshToken reloaded =
                refreshTokenRepository.findById(token.getId())
                        .orElseThrow();

        assertTrue(reloaded.isRevoked());
        assertNotNull(reloaded.getRevokedAt());
    }

    private EmployeeAccount createAccount() {

        EmployeeAccount account = new EmployeeAccount();

        account.setName("Test Employee");
        account.setEmail("employee@quickmart.com");
        account.setPassword("$2a$encoded-password");
        account.setRole(EmployeeRole.STORE_EMPLOYEE);
        account.setAccountStatus(EmployeeAccountStatus.ACTIVE);

        return account;
    }
}
