package com.posservice.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.posservice.model.PosOutboxEvent;

public interface PosOutboxEventRepository extends JpaRepository<PosOutboxEvent, Long> {

    List<PosOutboxEvent> findTop100ByPublishStatusOrderByCreatedAtAsc(String publishStatus);
}
