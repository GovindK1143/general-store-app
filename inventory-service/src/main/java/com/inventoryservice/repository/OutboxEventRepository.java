package com.inventoryservice.repository;

import java.util.Optional;

import com.inventoryservice.model.OutboxEvent;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import org.springframework.data.repository.query.Param;

import org.springframework.stereotype.Repository;

@Repository
public interface OutboxEventRepository
        extends JpaRepository<OutboxEvent, Long> {

    // =========================================================
    // BASIC EVENT LOOKUP
    // =========================================================

    Optional<OutboxEvent> findByEventId(
            String eventId
    );

    boolean existsByEventId(
            String eventId
    );

    // =========================================================
    // LOCK NEXT ELIGIBLE OUTBOX EVENT
    // =========================================================

    /*
     * Select only one eligible event.
     *
     * Eligible events:
     *
     * 1. PENDING events whose retry time has arrived.
     * 2. PROCESSING events whose processing lease
     *    expired four minutes ago or earlier.
     *
     * FOR UPDATE SKIP LOCKED allows multiple instances
     * to process different records.
     *
     * MySQL UTC time is used for lease and retry checks.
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
                                    INTERVAL 4 MINUTE
                                )
                        )
                    ORDER BY created_at, id
                    LIMIT 1
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    Optional<OutboxEvent> lockNext();

    // =========================================================
    // START PUBLISHING ATTEMPT
    // =========================================================

    /*
     * Change the event from PENDING to PROCESSING.
     *
     * The expected retry count protects against
     * unexpected concurrent changes.
     */

    @Modifying
    @Query(
            value = """
                    UPDATE outbox_events
                    SET
                        publish_status = 'PROCESSING',
                        processing_started_at = UTC_TIMESTAMP(6),
                        next_attempt_at = NULL
                    WHERE id = :id
                      AND publish_status = 'PENDING'
                      AND retry_count = :failures
                    """,
            nativeQuery = true
    )
    int startAttempt(
            @Param("id") Long id,
            @Param("failures") int failures
    );

    // =========================================================
    // COMPLETE SUCCESSFUL PUBLISHING ATTEMPT
    // =========================================================

    /*
     * Mark the event as PUBLISHED only after Kafka
     * acknowledges the message.
     *
     * The retry count prevents an older attempt from
     * completing a newer processing attempt.
     */

    @Modifying
    @Query(
            value = """
                    UPDATE outbox_events
                    SET
                        publish_status = 'PUBLISHED',
                        published_at = UTC_TIMESTAMP(6),
                        processing_started_at = NULL,
                        next_attempt_at = NULL,
                        last_error = NULL
                    WHERE id = :id
                      AND publish_status = 'PROCESSING'
                      AND retry_count = :failures
                    """,
            nativeQuery = true
    )
    int finishAttempt(
            @Param("id") Long id,
            @Param("failures") int failures
    );

    // =========================================================
    // RECORD FAILED PUBLISHING ATTEMPT
    // =========================================================

    /*
     * If the retry budget is exhausted, mark the
     * event as FAILED.
     *
     * Otherwise return it to PENDING and calculate
     * the next retry time.
     *
     * The expected status and retry count prevent
     * late results from overwriting newer attempts.
     */

    @Modifying
    @Query(
            value = """
                    UPDATE outbox_events
                    SET
                        publish_status =
                            CASE
                                WHEN :exhausted = 1
                                    THEN 'FAILED'
                                ELSE 'PENDING'
                            END,

                        processing_started_at = NULL,

                        retry_count = :newFailures,

                        last_error = :error,

                        next_attempt_at =
                            CASE
                                WHEN :exhausted = 1
                                    THEN NULL
                                ELSE TIMESTAMPADD(
                                    SECOND,
                                    :delaySeconds,
                                    UTC_TIMESTAMP(6)
                                )
                            END

                    WHERE id = :id
                      AND publish_status = :oldStatus
                      AND retry_count = :failures
                    """,
            nativeQuery = true
    )
    int recordFailure(
            @Param("id") Long id,

            @Param("oldStatus")
            String oldStatus,

            @Param("failures")
            int failures,

            @Param("newFailures")
            int newFailures,

            @Param("exhausted")
            int exhausted,

            @Param("delaySeconds")
            int delaySeconds,

            @Param("error")
            String error
    );
}