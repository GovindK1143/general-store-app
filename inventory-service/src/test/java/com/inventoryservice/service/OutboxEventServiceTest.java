package com.inventoryservice.service;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.concurrent.TimeoutException;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import com.inventoryservice.event.InventoryEventPublisher;

import com.inventoryservice.model.OutboxEvent;
import com.inventoryservice.model.enums.OutboxPublishStatus;

import com.inventoryservice.repository.OutboxEventRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class OutboxEventServiceTest {

    // =========================================================
    // MOCK DEPENDENCIES
    // =========================================================

    private final OutboxEventRepository repo =
            mock(OutboxEventRepository.class);

    private final InventoryEventPublisher publisher =
            mock(InventoryEventPublisher.class);

    private OutboxEventService service;

    // =========================================================
    // TEST SETUP
    // =========================================================

    @BeforeEach
    void setUp() {

        PlatformTransactionManager tx =
                mock(PlatformTransactionManager.class);

        when(tx.getTransaction(any()))
                .thenAnswer(
                        call -> new SimpleTransactionStatus()
                );

        service = new OutboxEventService(
                repo,
                publisher,
                tx
        );
    }

    // =========================================================
    // TEST EVENT BUILDER
    // =========================================================

    private OutboxEvent event(
            long id,
            OutboxPublishStatus status,
            int failures) {

        OutboxEvent row = new OutboxEvent();

        row.setId(id);

        row.setEventId(
                "event-" + id
        );

        row.setPayload(
                JsonNodeFactory.instance
                        .objectNode()
                        .put(
                                "eventId",
                                row.getEventId()
                        )
        );

        row.setPublishStatus(status);

        row.setRetryCount(failures);

        return row;
    }

    // =========================================================
    // TEST 1: PROCESS ONE EVENT AT A TIME
    // =========================================================

    @Test
    void claimsSecondEventOnlyAfterFinishingFirst()
            throws Exception {

        OutboxEvent first =
                event(
                        1,
                        OutboxPublishStatus.PENDING,
                        0
                );

        OutboxEvent second =
                event(
                        2,
                        OutboxPublishStatus.PENDING,
                        3
                );

        when(repo.lockNext())
                .thenReturn(
                        Optional.of(first),
                        Optional.of(second),
                        Optional.empty()
                );

        when(repo.startAttempt(
                anyLong(),
                anyInt()
        )).thenReturn(1);

        when(repo.finishAttempt(
                anyLong(),
                anyInt()
        )).thenReturn(1);

        service.publishPendingEvents();

        var calls = inOrder(repo, publisher);

        calls.verify(repo)
                .startAttempt(1L, 0);

        calls.verify(publisher)
                .publish(
                        "event-1",
                        first.getPayload()
                );

        calls.verify(repo)
                .finishAttempt(1L, 0);

        calls.verify(repo)
                .startAttempt(2L, 3);

        calls.verify(publisher)
                .publish(
                        "event-2",
                        second.getPayload()
                );

        calls.verify(repo)
                .finishAttempt(2L, 3);
    }

    // =========================================================
    // TEST 2: NINTH FAILURE AND EXPIRED LEASE
    // =========================================================

    @Test
    void ninthFailureAndLostLeaseExhaustBudgetWithoutAnotherSend() {

        when(repo.lockNext())
                .thenReturn(
                        Optional.of(
                                event(
                                        1,
                                        OutboxPublishStatus.PROCESSING,
                                        9
                                )
                        )
                );

        service.publishPendingEvents();

        verify(repo).recordFailure(
                eq(1L),
                eq("PROCESSING"),
                eq(9),
                eq(10),
                eq(1),
                eq(0),
                contains("lease expired")
        );

        verifyNoInteractions(publisher);
    }

    // =========================================================
    // TEST 3: STALE LEASE RECOVERY AND RETRY DELAY
    // =========================================================

    @Test
    void lostLeaseCountsOnceAndBacksOff() {

        when(repo.lockNext())
                .thenReturn(
                        Optional.of(
                                event(
                                        2,
                                        OutboxPublishStatus.PROCESSING,
                                        2
                                )
                        )
                );

        service.publishPendingEvents();

        verify(repo).recordFailure(
                eq(2L),
                eq("PROCESSING"),
                eq(2),
                eq(3),
                eq(0),
                eq(8),
                contains("lease expired")
        );

        verifyNoInteractions(publisher);
    }

    // =========================================================
    // TEST 4: RETRY COUNT MUST NOT INCREASE FROM 10 TO 11
    // =========================================================

    @Test
    void fullBudgetStaysAtTen() {

        when(repo.lockNext())
                .thenReturn(
                        Optional.of(
                                event(
                                        3,
                                        OutboxPublishStatus.PROCESSING,
                                        10
                                )
                        )
                );

        service.publishPendingEvents();

        verify(repo).recordFailure(
                eq(3L),
                eq("PROCESSING"),
                eq(10),
                eq(10),
                eq(1),
                eq(0),
                anyString()
        );

        verifyNoInteractions(publisher);
    }

    // =========================================================
    // TEST 5: EXTRACT NESTED KAFKA ERROR
    // =========================================================

    @Test
    void nestedSendErrorRecordsCauseAndStopsAtTen()
            throws Exception {

        OutboxEvent row = event(
                4,
                OutboxPublishStatus.PENDING,
                9
        );

        when(repo.lockNext())
                .thenReturn(
                        Optional.of(row)
                );

        when(repo.startAttempt(4L, 9))
                .thenReturn(1);

        doThrow(
                new IllegalStateException(
                        "Send failed",
                        new TimeoutException(
                                "test timeout"
                        )
                )
        ).when(publisher)
                .publish(
                        "event-4",
                        row.getPayload()
                );

        service.publishPendingEvents();

        verify(repo).recordFailure(
                4L,
                "PROCESSING",
                9,
                10,
                1,
                0,
                "java.util.concurrent.TimeoutException: test timeout"
        );

        verify(repo, never())
                .finishAttempt(
                        anyLong(),
                        anyInt()
                );
    }

    // =========================================================
    // TEST 6: DATABASE FAILURE AFTER KAFKA ACKNOWLEDGEMENT
    // =========================================================

    @Test
    void databaseErrorAfterAcknowledgementIsNotASendFailure() {

        OutboxEvent row = event(
                5,
                OutboxPublishStatus.PENDING,
                0
        );

        when(repo.lockNext())
                .thenReturn(
                        Optional.of(row)
                );

        when(repo.startAttempt(5L, 0))
                .thenReturn(1);

        when(repo.finishAttempt(5L, 0))
                .thenThrow(
                        new IllegalStateException(
                                "DB unavailable"
                        )
                );

        service.publishPendingEvents();

        verify(repo, never())
                .recordFailure(
                        anyLong(),
                        anyString(),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyString()
                );
    }
}