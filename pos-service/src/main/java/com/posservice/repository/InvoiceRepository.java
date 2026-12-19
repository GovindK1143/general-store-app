package com.posservice.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.posservice.model.Invoice;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    Optional<Invoice> findByInvoiceNumber(String invoiceNumber);

    Optional<Invoice> findByPosTransactionId(Long posTransactionId);

    Page<Invoice> findByStoreIdAndIssuedAtBetween(
            Long storeId, LocalDateTime from, LocalDateTime to, Pageable pageable);
}
