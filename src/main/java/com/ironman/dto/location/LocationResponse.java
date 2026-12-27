package com.ironman.dto.location;

import com.ironman.model.DeliveryLocation;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** @param orderId empty: he is not on the way to anybody, and this is where he was last */
public record LocationResponse(
        UUID deliveryManId,
        String deliveryManName,
        BigDecimal latitude,
        BigDecimal longitude,
        BigDecimal accuracy,
        UUID orderId,
        String orderNumber,
        Instant updatedAt
) {
    public static LocationResponse from(DeliveryLocation loc, boolean onTheRoad) {
        return new LocationResponse(
                loc.getDeliveryMan().getId(),
                loc.getDeliveryMan().getFullName(),
                loc.getLatitude(),
                loc.getLongitude(),
                loc.getAccuracy(),
                onTheRoad ? loc.getOrder().getId()          : null,
                onTheRoad ? loc.getOrder().getOrderNumber() : null,
                loc.getUpdatedAt()
        );
    }
}
