package com.inventoryservice.service;

import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.JsonNode;

import com.inventoryservice.event.InventoryEventPublisher;

import com.inventoryservice.model.OutboxEvent;
import com.inventoryservice.model.enums.OutboxPublishStatus;

import com.inventoryservice.repository.OutboxEventRepository;

import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Slf4j
public class OutboxEventService {

    // =========================================================
    // CONFIGURATION
    // =========================================================

    private static final int MAX_FAILURES = 10;

    private static final int MAX_PER_POLL = 50;

    // =========================================================
    // DEPENDENCIES
    // =========================================================

    private final OutboxEventRepository outboxRepository;

    private final InventoryEventPublisher eventPublisher;

    private final TransactionTemplate transactionTemplate;

    /*
     * Prevent overlapping scheduler execution
     * inside the same application instance.
     */

    private final AtomicBoolean publishing =
            new AtomicBoolean(false);

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    public OutboxEventService(
            OutboxEventRepository outboxRepository,
            InventoryEventPublisher eventPublisher,
            PlatformTransactionManager transactionManager) {

        this.outboxRepository = outboxRepository;
        this.eventPublisher = eventPublisher;

        this.transactionTemplate =
                new TransactionTemplate(transactionManager);
    }

    // =========================================================
    // PERIODIC OUTBOX PUBLISHING
    // =========================================================

    @Scheduled(
            fixedDelayString =
                    "${inventory.outbox.poll-interval-ms:1000}"
    )
    public void publishPendingEvents() {

        /*
         * Prevent overlapping execution within
         * this application instance.
         */

        if (!publishing.compareAndSet(false, true)) {
            return;
        }

        try {

            for (
                    int i = 0;
                    i < MAX_PER_POLL
                            && !Thread.currentThread().isInterrupted();
                    i++
            ) {

                // ---------------------------------------------
                // STEP 1: CLAIM ONE EVENT
                // ---------------------------------------------

                Attempt attempt =
                        transactionTemplate.execute(
                                status -> claimNext()
                        );

                /*
                 * No more eligible events or a stale
                 * processing attempt was handled.
                 */

                if (attempt == null) {
                    break;
                }

                // ---------------------------------------------
                // STEP 2: PUBLISH EVENT TO KAFKA
                // ---------------------------------------------

                /*
                 * The claim transaction has completed.
                 *
                 * Kafka publishing occurs outside the
                 * database transaction.
                 *
                 * Other events remain available for
                 * processing by other application instances.
                 */

                try {

                    eventPublisher.publish(
                            attempt.eventId(),
                            attempt.payload()
                    );

                } catch (Exception failure) {

                    log.error(
                            "Unable to publish outbox event {}",
                            attempt.eventId(),
                            failure
                    );

                    // Record the failed publishing attempt.

                    transactionTemplate.executeWithoutResult(
                            status -> fail(
                                    attempt,
                                    OutboxPublishStatus.PROCESSING,
                                    describe(failure)
                            )
                    );

                    /*
                     * Stop this polling cycle after a send
                     * failure to avoid blocking on additional
                     * Kafka sends during an outage.
                     */

                    break;
                }

                // ---------------------------------------------
                // STEP 3: RECORD KAFKA ACKNOWLEDGEMENT
                // ---------------------------------------------

                /*
                 * Kafka has acknowledged the event.
                 *
                 * If the database update fails, the event
                 * remains eligible for lease recovery.
                 *
                 * Any redelivery retains the same event ID.
                 */

                try {

                    transactionTemplate.executeWithoutResult(
                            status -> {

                                int updated =
                                        outboxRepository.finishAttempt(
                                                attempt.id(),
                                                attempt.failures()
                                        );

                                if (updated == 0) {

                                    log.warn(
                                            "Ignored late acknowledgement "
                                                    + "for event {}",
                                            attempt.eventId()
                                    );
                                }
                            }
                    );

                } catch (RuntimeException error) {

                    log.error(
                            "Kafka acknowledged {} but the "
                                    + "outbox update failed",
                            attempt.eventId(),
                            error
                    );

                    break;
                }
            }

        } catch (RuntimeException error) {

            log.error(
                    "Error while processing inventory outbox",
                    error
            );

        } finally {

            publishing.set(false);
        }
    }

    // =========================================================
    // CLAIM NEXT ELIGIBLE EVENT
    // =========================================================

    private Attempt claimNext() {

        OutboxEvent event =
                outboxRepository
                        .lockNext()
                        .orElse(null);

        if (event == null) {
            return null;
        }

        OutboxPublishStatus state =
                event.getPublishStatus();

        Attempt attempt = new Attempt(
                event.getId(),
                event.getEventId(),
                event.getRetryCount(),
                event.getPayload()
        );

        // -----------------------------------------------------
        // CASE 1: STALE PROCESSING LEASE
        // -----------------------------------------------------

        /*
         * A previous publisher may have crashed,
         * timed out or lost database connectivity.
         *
         * Count this abandoned attempt once and
         * apply the normal retry delay.
         *
         * Delivery status is unknown because Kafka
         * may already have received the message.
         */

        if (state == OutboxPublishStatus.PROCESSING) {

            fail(
                    attempt,
                    state,
                    "Processing lease expired. "
                            + "Kafka delivery is unknown."
            );

            return null;
        }

        // -----------------------------------------------------
        // CASE 2: UNEXPECTED EVENT STATUS
        // -----------------------------------------------------

        if (state != OutboxPublishStatus.PENDING) {
            return null;
        }

        // -----------------------------------------------------
        // CASE 3: RETRY BUDGET ALREADY EXHAUSTED
        // -----------------------------------------------------

        if (attempt.failures() >= MAX_FAILURES) {

            fail(
                    attempt,
                    state,
                    "Retry budget already exhausted before claim"
            );

            return null;
        }

        // -----------------------------------------------------
        // CASE 4: START A NEW PUBLISHING ATTEMPT
        // -----------------------------------------------------

        int updated = outboxRepository.startAttempt(
                attempt.id(),
                attempt.failures()
        );

        if (updated != 1) {
            return null;
        }

        return attempt;
    }

    // =========================================================
    // RECORD FAILED EVENT
    // =========================================================

    private void fail(
            Attempt attempt,
            OutboxPublishStatus state,
            String reason) {

        int previous = attempt.failures();

        /*
         * Stop incrementing once the maximum
         * failure count is reached.
         */

        int count = previous >= MAX_FAILURES
                ? previous
                : previous + 1;

        boolean exhausted =
                count >= MAX_FAILURES;

        // -----------------------------------------------------
        // EXPONENTIAL RETRY BACKOFF
        // -----------------------------------------------------

        /*
         * Failure 1: 2 seconds
         * Failure 2: 4 seconds
         * Failure 3: 8 seconds
         * Failure 4: 16 seconds
         * Failure 5: 32 seconds
         * Failure 6: 64 seconds
         * Failure 7: 128 seconds
         * Failure 8: 256 seconds
         * Failure 9: 256 seconds
         * Failure 10: FAILED
         */

        int delaySeconds = exhausted
                ? 0
                : 1 << Math.min(count, 8);

        // -----------------------------------------------------
        // UPDATE DATABASE
        // -----------------------------------------------------

        int updated = outboxRepository.recordFailure(
                attempt.id(),
                state.name(),
                previous,
                count,
                exhausted ? 1 : 0,
                delaySeconds,
                reason
        );

        // -----------------------------------------------------
        // LOG PROCESSING RESULT
        // -----------------------------------------------------

        if (updated == 0) {

            log.warn(
                    "Ignored late failure for event {}",
                    attempt.eventId()
            );

        } else if (exhausted) {

            log.error(
                    "Outbox event {} exhausted its retry "
                            + "budget at {} failures",
                    attempt.eventId(),
                    count
            );

        } else {

            log.warn(
                    "Outbox event {} scheduled for retry "
                            + "{} in {} seconds",
                    attempt.eventId(),
                    count,
                    delaySeconds
            );
        }
    }

    // =========================================================
    // EXTRACT UNDERLYING EXCEPTION DETAILS
    // =========================================================

    private String describe(Exception exception) {

        Throwable cause = exception;

        /*
         * Follow nested exceptions to obtain a more
         * useful Kafka or network error.
         *
         * Limit traversal to avoid pathological
         * exception chains.
         */

        for (
                int i = 0;
                i < 16 && cause.getCause() != null;
                i++
        ) {
            cause = cause.getCause();
        }

        String message =
                cause.getClass().getName();

        if (cause.getMessage() != null
                && !cause.getMessage().isBlank()) {

            message += ": " + cause.getMessage();
        }

        /*
         * The database last_error column supports
         * a maximum of 1000 characters.
         */

        int length = message.codePointCount(
                0,
                message.length()
        );

        if (length <= 1000) {
            return message;
        }

        return message.substring(
                0,
                message.offsetByCodePoints(0, 1000)
        );
    }

    // =========================================================
    // PUBLISHING ATTEMPT SNAPSHOT
    // =========================================================

    private record Attempt(
            Long id,
            String eventId,
            int failures,
            JsonNode payload
    ) {
    }
}