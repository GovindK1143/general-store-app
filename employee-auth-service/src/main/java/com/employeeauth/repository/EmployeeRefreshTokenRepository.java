
package com.employeeauth.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.employeeauth.model.EmployeeRefreshToken;

public interface EmployeeRefreshTokenRepository
        extends JpaRepository<EmployeeRefreshToken, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT token
        FROM EmployeeRefreshToken token
        WHERE token.tokenHash = :tokenHash
    """)
    Optional<EmployeeRefreshToken> findByTokenHashForUpdate(
            @Param("tokenHash") String tokenHash
    );

    long deleteAllByEmployeeAccountId(Long employeeAccountId);
}
