package com.posservice.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.posservice.model.PosTransaction;

public interface PosTransactionRepository extends JpaRepository<PosTransaction, Long> {

    Optional<PosTransaction> findByPosTransactionNumber(String posTransactionNumber);

    Optional<PosTransaction> findByIdempotencyKey(String idempotencyKey);

    Page<PosTransaction> findByStoreIdAndCreatedAtBetween(
            Long storeId, LocalDateTime from, LocalDateTime to, Pageable pageable);

    Page<PosTransaction> findByStoreIdAndTransactionStatusAndCreatedAtBetween(
            Long storeId, String transactionStatus, LocalDateTime from, LocalDateTime to, Pageable pageable);

    List<PosTransaction> findByStoreIdAndEmployeeUserIdOrderByCreatedAtDesc(
            Long storeId, Long employeeUserId);
}
