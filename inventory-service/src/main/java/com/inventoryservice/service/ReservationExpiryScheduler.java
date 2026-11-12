
package com.inventoryservice.service;

import java.time.LocalDateTime;
import java.util.List;

import com.inventoryservice.model.InventoryReservation;
import com.inventoryservice.model.enums.ReservationStatus;

import com.inventoryservice.repository.InventoryReservationRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ReservationExpiryScheduler {

    private final InventoryReservationRepository reservationRepository;

    private final InventoryReservationService reservationService;

    @Scheduled(
            fixedDelayString =
                    "${inventory.reservation.expiry-scan-ms:30000}"
    )
    public void expireDueReservations() {

        LocalDateTime now = LocalDateTime.now();

        List<InventoryReservation> expiredReservations =
                reservationRepository
                        .findTop100ByStatusAndExpiresAtLessThanEqualOrderByExpiresAtAsc(
                                ReservationStatus.RESERVED,
                                now
                        );

        for (InventoryReservation reservation : expiredReservations) {

            try {

                reservationService.expireReservation(
                        reservation.getId()
                );

                log.info(
                        "Processed expired inventory reservation ID: {}",
                        reservation.getId()
                );

            } catch (Exception exception) {

                log.error(
                        "Failed to expire inventory reservation ID: {}",
                        reservation.getId(),
                        exception
                );
            }
        }
    }
}
