package com.employeeauth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.employeeauth.dto.EmployeeLoginResponse;
import com.employeeauth.dto.InternalEmployeeAccountCreateRequest;
import com.employeeauth.dto.InternalEmployeeAccountResponse;

import com.employeeauth.exception.InvalidEmployeeCredentialsException;

import com.employeeauth.model.EmployeeAccount;
import com.employeeauth.model.EmployeeAccountStatus;
import com.employeeauth.model.EmployeeRole;
import com.employeeauth.model.EmployeeRefreshToken;

import com.employeeauth.repository.EmployeeAccountRepository;
import com.employeeauth.repository.EmployeeRefreshTokenRepository;

import com.employeeauth.security.EmployeeJwtService;

@Service
public class EmployeeAuthService {

    private final EmployeeAccountRepository accountRepository;

    private final EmployeeRefreshTokenRepository refreshTokenRepository;

    private final PasswordEncoder passwordEncoder;

    private final EmployeeJwtService jwtService;

    private final long refreshExpirationSeconds;

    private final SecureRandom secureRandom = new SecureRandom();

    public EmployeeAuthService(
            EmployeeAccountRepository accountRepository,
            EmployeeRefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            EmployeeJwtService jwtService,
            @Value("${employee-auth.jwt.refresh-token-expiration-seconds}")
            long refreshExpirationSeconds) {

        this.accountRepository = accountRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshExpirationSeconds = refreshExpirationSeconds;
    }

    /*
     * INTERNAL EMPLOYEE ACCOUNT PROVISIONING
     *
     * Called by Store Service using the internal service key.
     */
    @Transactional
    public InternalEmployeeAccountResponse createInternalAccount(
            InternalEmployeeAccountCreateRequest request) {

        if (request.role() == EmployeeRole.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "ADMIN accounts cannot be created through employee provisioning"
            );
        }

        String normalizedEmail = request.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        if (accountRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Employee email already exists"
            );
        }

        EmployeeAccount account = new EmployeeAccount();

        account.setName(request.name().trim());
        account.setEmail(normalizedEmail);

        // Never store the temporary password as plain text.
        account.setPassword(
                passwordEncoder.encode(request.password())
        );

        account.setRole(request.role());
        account.setAccountStatus(EmployeeAccountStatus.ACTIVE);

        try {
            EmployeeAccount saved =
                    accountRepository.saveAndFlush(account);

            return new InternalEmployeeAccountResponse(
                    saved.getId(),
                    saved.getName(),
                    saved.getEmail(),
                    saved.getRole().name(),
                    saved.getAccountStatus().name()
            );

        } catch (DataIntegrityViolationException exception) {

            // Also handles concurrent requests for the same email.
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Employee email already exists"
            );
        }
    }

    /*
     * COMPENSATION DELETE
     *
     * Store Service calls this only if profile creation fails
     * after the Employee Auth account has been created.
     */
    @Transactional
    public void deleteInternalAccount(Long employeeAccountId) {

        EmployeeAccount account = accountRepository
                .findById(employeeAccountId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Employee account not found"
                ));

        if (account.getRole() == EmployeeRole.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "ADMIN account cannot be deleted through provisioning compensation"
            );
        }

        refreshTokenRepository
                .deleteAllByEmployeeAccountId(employeeAccountId);

        accountRepository.delete(account);
    }

    /*
     * EMPLOYEE LOGIN
     */
    @Transactional
    public EmployeeLoginResponse login(
            String email,
            String rawPassword) {

        EmployeeAccount account = accountRepository
                .findByEmailIgnoreCase(email.trim())
                .orElseThrow(
                        InvalidEmployeeCredentialsException::new
                );

        if (account.getAccountStatus() != EmployeeAccountStatus.ACTIVE) {
            throw new InvalidEmployeeCredentialsException();
        }

        if (!passwordEncoder.matches(
                rawPassword,
                account.getPassword())) {

            throw new InvalidEmployeeCredentialsException();
        }

        return createTokenResponse(account);
    }

    /*
     * REFRESH TOKEN ROTATION
     */
    @Transactional(
            noRollbackFor = InvalidEmployeeCredentialsException.class
    )
    public EmployeeLoginResponse refresh(String rawRefreshToken) {

        String tokenHash = hashToken(rawRefreshToken);

        EmployeeRefreshToken storedToken =
                refreshTokenRepository
                        .findByTokenHashForUpdate(tokenHash)
                        .orElseThrow(
                                InvalidEmployeeCredentialsException::new
                        );

        if (storedToken.isRevoked() || storedToken.isExpired()) {
            throw new InvalidEmployeeCredentialsException();
        }

        EmployeeAccount account = accountRepository
                .findById(storedToken.getEmployeeAccountId())
                .orElseThrow(
                        InvalidEmployeeCredentialsException::new
                );

        if (account.getAccountStatus() != EmployeeAccountStatus.ACTIVE) {

            storedToken.setRevokedAt(LocalDateTime.now());

            throw new InvalidEmployeeCredentialsException();
        }

        // Revoke the existing refresh token before issuing another.
        storedToken.setRevokedAt(LocalDateTime.now());

        return createTokenResponse(account);
    }

    /*
     * LOGOUT
     */
    @Transactional
    public void logout(String rawRefreshToken) {

        String tokenHash = hashToken(rawRefreshToken);

        refreshTokenRepository
                .findByTokenHashForUpdate(tokenHash)
                .ifPresent(token -> {

                    if (!token.isRevoked()) {
                        token.setRevokedAt(LocalDateTime.now());
                    }
                });
    }

    /*
     * ACCESS TOKEN + REFRESH TOKEN RESPONSE
     */
    private EmployeeLoginResponse createTokenResponse(
            EmployeeAccount account) {

        String accessToken = jwtService.generateToken(account);

        String refreshToken = generateRefreshToken();

        EmployeeRefreshToken storedToken =
                new EmployeeRefreshToken();

        storedToken.setEmployeeAccountId(account.getId());

        storedToken.setTokenHash(
                hashToken(refreshToken)
        );

        storedToken.setExpiresAt(
                LocalDateTime.now()
                        .plusSeconds(refreshExpirationSeconds)
        );

        refreshTokenRepository.save(storedToken);

        EmployeeLoginResponse.EmployeeDetails employee =
                new EmployeeLoginResponse.EmployeeDetails(
                        account.getId(),
                        account.getName(),
                        account.getEmail(),
                        account.getRole().name()
                );

        return new EmployeeLoginResponse(
                accessToken,
                refreshToken,
                "Bearer",
                jwtService.getExpirationSeconds(),
                employee
        );
    }

    /*
     * GENERATE RANDOM REFRESH TOKEN
     */
    private String generateRefreshToken() {

        byte[] bytes = new byte[64];

        secureRandom.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    /*
     * STORE ONLY SHA-256 HASH OF REFRESH TOKEN
     */
    private String hashToken(String token) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    token.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "Unable to hash refresh token",
                    exception
            );
        }
    }
}
