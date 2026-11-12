
package com.inventoryservice.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.JsonNode;

import com.inventoryservice.event.InventoryEventPublisher;

import com.inventoryservice.model.OutboxEvent;
import com.inventoryservice.model.enums.OutboxPublishStatus;

import com.inventoryservice.repository.OutboxEventRepository;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Slf4j
public class OutboxEventService {

    private static final int MAX_RETRIES = 10;

    private final OutboxEventRepository outboxRepository;

    private final InventoryEventPublisher eventPublisher;

    private final AtomicBoolean publishing = new AtomicBoolean(false);

    private final TransactionTemplate transactionTemplate;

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

        // Prevent overlapping execution in this application instance.
        if (!publishing.compareAndSet(false, true)) {
            return;
        }

        try {

            List<OutboxMessage> messages = claimNextBatch();

            for (OutboxMessage message : messages) {

                try {

                    eventPublisher.publish(
                            message.eventId(),
                            message.payload()
                    );

                    markPublished(message.eventId());

                } catch (Exception exception) {

                    log.error(
                            "Unable to publish outbox event {}",
                            message.eventId(),
                            exception
                    );

                    markFailed(
                            message.eventId(),
                            exception
                    );
                }
            }

        } catch (Exception exception) {

            log.error(
                    "Error while processing inventory outbox batch",
                    exception
            );

        } finally {

            publishing.set(false);
        }
    }


    // =========================================================
    // CLAIM EVENTS
    // Database transaction completes before Kafka publishing.
    // =========================================================

    private List<OutboxMessage> claimNextBatch() {

        List<OutboxMessage> messages =
                transactionTemplate.execute(status -> {

                    List<OutboxEvent> events =
                            outboxRepository.claimNextBatch();

                    List<OutboxMessage> claimed =
                            new ArrayList<>();

                    LocalDateTime now = LocalDateTime.now();

                    for (OutboxEvent event : events) {

                        boolean staleProcessing =
                                event.getPublishStatus()
                                        == OutboxPublishStatus.PROCESSING;

                        int retryCount =
                                event.getRetryCount() == null
                                        ? 0
                                        : event.getRetryCount();

                        // Prevent a permanently abandoned event
                        // from being reclaimed indefinitely.
                        if (staleProcessing
                                && retryCount >= MAX_RETRIES) {

                            event.setPublishStatus(
                                    OutboxPublishStatus.FAILED
                            );

                            event.setProcessingStartedAt(null);

                            event.setNextAttemptAt(null);

                            event.setLastError(
                                    "Maximum attempts reached after stale processing lease recovery"
                            );

                            continue;
                        }

                        if (staleProcessing) {
                            retryCount++;

                            event.setRetryCount(retryCount);

                            event.setLastError(
                                    "Recovered an abandoned processing lease"
                            );
                        }

                        event.setPublishStatus(
                                OutboxPublishStatus.PROCESSING
                        );

                        event.setProcessingStartedAt(now);

                        event.setNextAttemptAt(null);

                        claimed.add(
                                new OutboxMessage(
                                        event.getEventId(),
                                        event.getPayload() == null
                                                ? null
                                                : event.getPayload().deepCopy()
                                )
                        );
                    }

                    outboxRepository.saveAllAndFlush(events);

                    return claimed;
                });

        return messages == null ? List.of() : messages;
    }


    // =========================================================
    // MARK EVENT AS PUBLISHED
    // Only called after Kafka acknowledgement.
    // =========================================================

    private void markPublished(String eventId) {

        transactionTemplate.executeWithoutResult(status -> {

            OutboxEvent event =
                    outboxRepository.findByEventIdForUpdate(eventId)
                            .orElse(null);

            if (event == null) {
                return;
            }

            // Do not overwrite a state changed by another process.
            if (event.getPublishStatus()
                    != OutboxPublishStatus.PROCESSING) {
                return;
            }

            event.setPublishStatus(
                    OutboxPublishStatus.PUBLISHED
            );

            event.setPublishedAt(LocalDateTime.now());

            event.setProcessingStartedAt(null);

            event.setNextAttemptAt(null);

            event.setLastError(null);

            outboxRepository.save(event);
        });
    }


    // =========================================================
    // RETRY FAILED PUBLISHING
    // =========================================================

    private void markFailed(
            String eventId,
            Exception exception) {

        transactionTemplate.executeWithoutResult(status -> {

            OutboxEvent event =
                    outboxRepository.findByEventIdForUpdate(eventId)
                            .orElse(null);

            if (event == null) {
                return;
            }

            if (event.getPublishStatus()
                    != OutboxPublishStatus.PROCESSING) {
                return;
            }

            int retryCount =
                    event.getRetryCount() == null
                            ? 0
                            : event.getRetryCount();

            retryCount++;

            event.setRetryCount(retryCount);

            event.setLastError(
                    truncateError(exception.getMessage())
            );

            event.setProcessingStartedAt(null);

            if (retryCount >= MAX_RETRIES) {

                event.setPublishStatus(
                        OutboxPublishStatus.FAILED
                );

                event.setNextAttemptAt(null);

                log.error(
                        "Outbox event {} permanently failed after {} attempts",
                        eventId,
                        retryCount
                );

            } else {

                event.setPublishStatus(
                        OutboxPublishStatus.PENDING
                );

                long retryDelaySeconds =
                        Math.min(
                                300L,
                                1L << Math.min(retryCount, 8)
                        );

                event.setNextAttemptAt(
                        LocalDateTime.now()
                                .plusSeconds(retryDelaySeconds)
                );

                log.warn(
                        "Outbox event {} scheduled for retry {} in {} seconds",
                        eventId,
                        retryCount,
                        retryDelaySeconds
                );
            }

            outboxRepository.save(event);
        });
    }


    // =========================================================
    // ERROR HANDLING
    // =========================================================

    private String truncateError(String message) {

        if (message == null || message.isBlank()) {
            return "Unknown Kafka publishing error";
        }

        return message.length() > 1000
                ? message.substring(0, 1000)
                : message;
    }


    // =========================================================
    // DETACHED MESSAGE SNAPSHOT
    // =========================================================

    private record OutboxMessage(
            String eventId,
            JsonNode payload
    ) {
    }
}
