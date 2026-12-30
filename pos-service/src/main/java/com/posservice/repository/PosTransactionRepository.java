package com.posservice.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.posservice.model.PosTransaction;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PosTransactionRepository
        extends JpaRepository<PosTransaction, Long> {

    Optional<PosTransaction> findByPosTransactionNumber(
            String posTransactionNumber
    );

    Optional<PosTransaction> findByIdempotencyKey(
            String idempotencyKey
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT DISTINCT t
            FROM PosTransaction t
            LEFT JOIN FETCH t.items
            WHERE t.id = :id
            """)
    Optional<PosTransaction> findByIdForUpdate(
            @Param("id") Long id
    );

    Page<PosTransaction> findByStoreIdAndCreatedAtBetween(
            Long storeId,
            LocalDateTime from,
            LocalDateTime to,
            Pageable pageable
    );

    Page<PosTransaction>
    findByStoreIdAndTransactionStatusAndCreatedAtBetween(
            Long storeId,
            String transactionStatus,
            LocalDateTime from,
            LocalDateTime to,
            Pageable pageable
    );

    List<PosTransaction>
    findByStoreIdAndEmployeeUserIdOrderByCreatedAtDesc(
            Long storeId,
            Long employeeUserId
    );

    List<PosTransaction>
    findByStoreIdAndEmployeeAccountIdOrderByCreatedAtDesc(
            Long storeId,
            Long employeeAccountId
    );
}