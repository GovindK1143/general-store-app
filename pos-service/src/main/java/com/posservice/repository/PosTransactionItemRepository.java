package com.posservice.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.posservice.model.PosTransactionItem;

public interface PosTransactionItemRepository extends JpaRepository<PosTransactionItem, Long> {

    List<PosTransactionItem> findByPosTransactionId(Long posTransactionId);
}
