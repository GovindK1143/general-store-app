
package com.orderservice.service;

import com.orderservice.client.StoreServiceClient;
import com.orderservice.dto.OnlineStoreResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@Service
public class OnlineStoreSelectionService {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private final StoreServiceClient storeServiceClient;

    public OnlineStoreSelectionService(StoreServiceClient storeServiceClient) {
        this.storeServiceClient = storeServiceClient;
    }

    public List<StoreCandidate> findEligibleStores(
            BigDecimal deliveryLatitude,
            BigDecimal deliveryLongitude) {

        validateCoordinates(deliveryLatitude, deliveryLongitude);

        List<OnlineStoreResponse> stores =
                storeServiceClient.getOnlineEligibleStores();

        if (stores == null || stores.isEmpty()) {
            return List.of();
        }

        return stores.stream()
                .filter(Objects::nonNull)
                .filter(this::isEligibleStore)
                .map(store -> {
                    double distance = calculateDistanceKm(
                            deliveryLatitude.doubleValue(),
                            deliveryLongitude.doubleValue(),
                            store.latitude().doubleValue(),
                            store.longitude().doubleValue()
                    );

                    double radius =
                            store.maxDeliveryRadiusKm().doubleValue();

                    return new MeasuredStore(store, distance, radius);
                })
                .filter(store ->
                        store.distanceKm() <= store.radiusKm())
                .sorted(Comparator.comparingDouble(
                        MeasuredStore::distanceKm))
                .map(store -> new StoreCandidate(
                        store.store(),
                        BigDecimal.valueOf(store.distanceKm())
                                .setScale(2, RoundingMode.HALF_UP)
                ))
                .toList();
    }

    private boolean isEligibleStore(OnlineStoreResponse store) {
        return store.id() != null
                && store.latitude() != null
                && store.longitude() != null
                && isValidLatitude(store.latitude())
                && isValidLongitude(store.longitude())
                && store.maxDeliveryRadiusKm() != null
                && store.maxDeliveryRadiusKm().compareTo(BigDecimal.ZERO) > 0
                && Boolean.TRUE.equals(store.onlineFulfillmentEnabled())
                && "ACTIVE".equalsIgnoreCase(store.status());
    }

    private void validateCoordinates(
            BigDecimal latitude,
            BigDecimal longitude) {

        if (latitude == null || longitude == null) {
            throw new IllegalArgumentException(
                    "Delivery address coordinates are required for online orders. "
                            + "Please update your saved delivery address."
            );
        }

        if (!isValidLatitude(latitude) || !isValidLongitude(longitude)) {
            throw new IllegalArgumentException(
                    "Delivery address coordinates are invalid."
            );
        }
    }

    private boolean isValidLatitude(BigDecimal latitude) {
        return latitude.compareTo(BigDecimal.valueOf(-90)) >= 0
                && latitude.compareTo(BigDecimal.valueOf(90)) <= 0;
    }

    private boolean isValidLongitude(BigDecimal longitude) {
        return longitude.compareTo(BigDecimal.valueOf(-180)) >= 0
                && longitude.compareTo(BigDecimal.valueOf(180)) <= 0;
    }

    private double calculateDistanceKm(
            double latitude1,
            double longitude1,
            double latitude2,
            double longitude2) {

        double latDistance = Math.toRadians(latitude2 - latitude1);
        double lonDistance = Math.toRadians(longitude2 - longitude1);

        double a = Math.sin(latDistance / 2) * Math.sin(latDistance / 2)
                + Math.cos(Math.toRadians(latitude1))
                * Math.cos(Math.toRadians(latitude2))
                * Math.sin(lonDistance / 2)
                * Math.sin(lonDistance / 2);

        double c = 2 * Math.atan2(
                Math.sqrt(a),
                Math.sqrt(1 - a)
        );

        return EARTH_RADIUS_KM * c;
    }

    public record StoreCandidate(
            OnlineStoreResponse store,
            BigDecimal distanceKm) {
    }

    private record MeasuredStore(
            OnlineStoreResponse store,
            double distanceKm,
            double radiusKm) {
    }
}
