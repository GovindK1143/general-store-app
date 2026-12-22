package com.employeeauth.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;

import com.employeeauth.dto.EmployeeLoginResponse;
import com.employeeauth.exception.InvalidEmployeeCredentialsException;
import com.employeeauth.model.EmployeeAccount;
import com.employeeauth.model.EmployeeAccountStatus;
import com.employeeauth.model.EmployeeRefreshToken;
import com.employeeauth.model.EmployeeRole;
import com.employeeauth.repository.EmployeeAccountRepository;
import com.employeeauth.repository.EmployeeRefreshTokenRepository;
import com.employeeauth.security.EmployeeJwtService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class EmployeeAuthServiceTests {

    @Mock
    private EmployeeAccountRepository accountRepository;

    @Mock
    private EmployeeRefreshTokenRepository refreshTokenRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private EmployeeJwtService jwtService;

    private EmployeeAuthService employeeAuthService;

    private EmployeeAccount activeAccount;

    @BeforeEach
    void setUp() {
        activeAccount = new EmployeeAccount();
        activeAccount.setId(8L);
        activeAccount.setName("Test Employee");
        activeAccount.setEmail("employee@quickmart.com");
        activeAccount.setPassword("$2a$encoded-password");
        activeAccount.setRole(EmployeeRole.STORE_EMPLOYEE);
        activeAccount.setAccountStatus(EmployeeAccountStatus.ACTIVE);

        lenient().when(jwtService.generateToken(activeAccount))
                .thenReturn("test-access-token");

        lenient().when(jwtService.getExpirationSeconds())
                .thenReturn(900L);

        lenient().when(refreshTokenRepository.save(any(EmployeeRefreshToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        employeeAuthService = new EmployeeAuthService(
                accountRepository,
                refreshTokenRepository,
                passwordEncoder,
                jwtService,
                604800L
        );
    }

    // ---------------------------------------------------------
    // LOGIN TESTS
    // ---------------------------------------------------------

    @Test
    void loginShouldSucceedForActiveEmployeeWithCorrectPassword() {

        when(accountRepository.findByEmailIgnoreCase(
                "employee@quickmart.com"))
                .thenReturn(Optional.of(activeAccount));

        when(passwordEncoder.matches(
                "CorrectPassword123",
                activeAccount.getPassword()))
                .thenReturn(true);

        EmployeeLoginResponse response =
                employeeAuthService.login(
                        "employee@quickmart.com",
                        "CorrectPassword123"
                );

        assertNotNull(response);
        assertEquals("test-access-token", response.getAccessToken());
        assertNotNull(response.getRefreshToken());
        assertEquals("Bearer", response.getTokenType());
        assertEquals(900L, response.getExpiresIn());

        assertEquals(
                8L,
                response.getEmployee().getEmployeeAccountId()
        );

        assertEquals(
                "employee@quickmart.com",
                response.getEmployee().getEmail()
        );

        assertEquals(
                "STORE_EMPLOYEE",
                response.getEmployee().getRole()
        );

        verify(refreshTokenRepository).save(any(EmployeeRefreshToken.class));
    }

    @Test
    void loginShouldRejectUnknownEmail() {

        when(accountRepository.findByEmailIgnoreCase(
                "unknown@quickmart.com"))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.login(
                        "unknown@quickmart.com",
                        "Password123"
                )
        );

        verify(passwordEncoder, never()).matches(any(), any());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void loginShouldRejectIncorrectPassword() {

        when(accountRepository.findByEmailIgnoreCase(
                "employee@quickmart.com"))
                .thenReturn(Optional.of(activeAccount));

        when(passwordEncoder.matches(
                "WrongPassword123",
                activeAccount.getPassword()))
                .thenReturn(false);

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.login(
                        "employee@quickmart.com",
                        "WrongPassword123"
                )
        );

        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void loginShouldRejectInactiveEmployee() {

        activeAccount.setAccountStatus(EmployeeAccountStatus.INACTIVE);

        when(accountRepository.findByEmailIgnoreCase(
                "employee@quickmart.com"))
                .thenReturn(Optional.of(activeAccount));

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.login(
                        "employee@quickmart.com",
                        "CorrectPassword123"
                )
        );

        verify(passwordEncoder, never()).matches(any(), any());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void loginShouldRejectLockedEmployee() {

        activeAccount.setAccountStatus(EmployeeAccountStatus.LOCKED);

        when(accountRepository.findByEmailIgnoreCase(
                "employee@quickmart.com"))
                .thenReturn(Optional.of(activeAccount));

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.login(
                        "employee@quickmart.com",
                        "CorrectPassword123"
                )
        );

        verify(passwordEncoder, never()).matches(any(), any());
        verify(refreshTokenRepository, never()).save(any());
    }

    // ---------------------------------------------------------
    // REFRESH TOKEN TESTS
    // ---------------------------------------------------------

    @Test
    void refreshShouldRotateValidRefreshToken() {

        String rawRefreshToken = "existing-refresh-token";

        EmployeeRefreshToken storedToken =
                createStoredToken(rawRefreshToken);

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.of(storedToken));

        when(accountRepository.findById(8L))
                .thenReturn(Optional.of(activeAccount));

        EmployeeLoginResponse response =
                employeeAuthService.refresh(rawRefreshToken);

        assertNotNull(response);
        assertEquals("test-access-token", response.getAccessToken());

        assertNotNull(response.getRefreshToken());
        assertNotEquals(rawRefreshToken, response.getRefreshToken());

        assertNotNull(storedToken.getRevokedAt());

        ArgumentCaptor<EmployeeRefreshToken> captor =
                ArgumentCaptor.forClass(EmployeeRefreshToken.class);

        verify(refreshTokenRepository).save(captor.capture());

        EmployeeRefreshToken replacement = captor.getValue();

        assertEquals(8L, replacement.getEmployeeAccountId());
        assertNotNull(replacement.getTokenHash());
        assertEquals(64, replacement.getTokenHash().length());

        assertTrue(
                Pattern.matches("[a-f0-9]{64}", replacement.getTokenHash())
        );

        assertNotEquals(
                response.getRefreshToken(),
                replacement.getTokenHash()
        );

        assertTrue(replacement.getExpiresAt().isAfter(LocalDateTime.now()));
    }

    @Test
    void refreshShouldRejectUnknownRefreshToken() {

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.refresh("unknown-token")
        );

        verify(accountRepository, never()).findById(any());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void refreshShouldRejectRevokedRefreshToken() {

        EmployeeRefreshToken token =
                createStoredToken("revoked-refresh-token");

        token.setRevokedAt(LocalDateTime.now().minusMinutes(5));

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.of(token));

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.refresh("revoked-refresh-token")
        );

        verify(accountRepository, never()).findById(any());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void refreshShouldRejectExpiredRefreshToken() {

        EmployeeRefreshToken token =
                createStoredToken("expired-refresh-token");

        token.setExpiresAt(LocalDateTime.now().minusMinutes(5));

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.of(token));

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.refresh("expired-refresh-token")
        );

        verify(accountRepository, never()).findById(any());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void refreshShouldRejectTokenWhenEmployeeIsInactiveAndRevokeIt() {

        EmployeeRefreshToken token =
                createStoredToken("inactive-employee-token");

        activeAccount.setAccountStatus(EmployeeAccountStatus.INACTIVE);

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.of(token));

        when(accountRepository.findById(8L))
                .thenReturn(Optional.of(activeAccount));

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.refresh("inactive-employee-token")
        );

        assertNotNull(token.getRevokedAt());

        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void refreshShouldRejectTokenWhenEmployeeIsLockedAndRevokeIt() {

        EmployeeRefreshToken token =
                createStoredToken("locked-employee-token");

        activeAccount.setAccountStatus(EmployeeAccountStatus.LOCKED);

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.of(token));

        when(accountRepository.findById(8L))
                .thenReturn(Optional.of(activeAccount));

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.refresh("locked-employee-token")
        );

        assertNotNull(token.getRevokedAt());

        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void refreshShouldRejectTokenWhenEmployeeAccountDoesNotExist() {

        EmployeeRefreshToken token =
                createStoredToken("orphan-refresh-token");

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.of(token));

        when(accountRepository.findById(8L))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidEmployeeCredentialsException.class,
                () -> employeeAuthService.refresh("orphan-refresh-token")
        );

        verify(refreshTokenRepository, never()).save(any());
    }

    // ---------------------------------------------------------
    // LOGOUT TESTS
    // ---------------------------------------------------------

    @Test
    void logoutShouldRevokeValidRefreshToken() {

        EmployeeRefreshToken token =
                createStoredToken("logout-refresh-token");

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.of(token));

        employeeAuthService.logout("logout-refresh-token");

        assertNotNull(token.getRevokedAt());
    }

    @Test
    void logoutShouldNotChangeAlreadyRevokedToken() {

        EmployeeRefreshToken token =
                createStoredToken("already-revoked-token");

        LocalDateTime originalRevokedAt =
                LocalDateTime.now().minusMinutes(10);

        token.setRevokedAt(originalRevokedAt);

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.of(token));

        employeeAuthService.logout("already-revoked-token");

        assertEquals(originalRevokedAt, token.getRevokedAt());
    }

    @Test
    void logoutShouldNotFailForUnknownToken() {

        when(refreshTokenRepository.findByTokenHashForUpdate(
                any(String.class)))
                .thenReturn(Optional.empty());

        assertDoesNotThrow(
                () -> employeeAuthService.logout("unknown-token")
        );
    }

    // ---------------------------------------------------------
    // TEST HELPERS
    // ---------------------------------------------------------

    private EmployeeRefreshToken createStoredToken(String rawToken) {

        EmployeeRefreshToken token = new EmployeeRefreshToken();

        token.setId(100L);
        token.setEmployeeAccountId(8L);
        token.setTokenHash(hashToken(rawToken));
        token.setExpiresAt(LocalDateTime.now().plusDays(7));

        return token;
    }

    private String hashToken(String rawToken) {

        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    rawToken.getBytes(java.nio.charset.StandardCharsets.UTF_8)
            );

            return java.util.HexFormat.of().formatHex(hash);

        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
