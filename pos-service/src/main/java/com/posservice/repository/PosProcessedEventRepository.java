package com.posservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.posservice.model.PosProcessedEvent;

public interface PosProcessedEventRepository extends JpaRepository<PosProcessedEvent, Long> {

    boolean existsByEventIdAndConsumerName(String eventId, String consumerName);
}
