
package com.inventoryservice.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import org.springframework.data.repository.query.Param;

import com.inventoryservice.model.OutboxEvent;

@Repository
public interface OutboxEventRepository
        extends JpaRepository<OutboxEvent, Long> {

    Optional<OutboxEvent> findByEventId(String eventId);

    boolean existsByEventId(String eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT event
            FROM OutboxEvent event
            WHERE event.eventId = :eventId
            """)
    Optional<OutboxEvent> findByEventIdForUpdate(
            @Param("eventId") String eventId
    );

    /*
     * Claim eligible events inside a short database transaction.
     *
     * SKIP LOCKED allows multiple Inventory Service instances
     * to process different rows without blocking one another.
     *
     * A PROCESSING record whose lease is older than two minutes
     * is eligible for recovery after a crashed publisher.
     */
    @Query(
            value = """
                    SELECT *
                    FROM outbox_events
                    WHERE
                        (
                            publish_status = 'PENDING'
                            AND (
                                next_attempt_at IS NULL
                                OR next_attempt_at <= UTC_TIMESTAMP(6)
                            )
                        )
                        OR
                        (
                            publish_status = 'PROCESSING'
                            AND processing_started_at <=
                                DATE_SUB(
                                    UTC_TIMESTAMP(6),
                                    INTERVAL 2 MINUTE
                                )
                        )
                    ORDER BY created_at ASC, id ASC
                    LIMIT 50
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    List<OutboxEvent> claimNextBatch();
}
