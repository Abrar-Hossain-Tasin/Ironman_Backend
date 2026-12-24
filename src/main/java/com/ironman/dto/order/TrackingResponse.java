package com.ironman.dto.order;

import com.ironman.model.OrderTracking;
import com.ironman.model.PartKind;
import com.ironman.model.UserRole;
import java.time.Instant;
import java.util.UUID;

/**
 * One line of the history of an order.
 *
 * @param part      empty: the whole order
 * @param updatedBy empty: the system, or somebody whose name is not for this reader
 */
public record TrackingResponse(
    UUID id,
    UUID orderId,
    String orderNumber,
    PartKind part,
    String status,
    String description,
    String updatedBy,
    UserRole actorRole,
    Instant timestamp
) {
  public static TrackingResponse from(OrderTracking tracking, boolean withName) {
    var user = tracking.getUpdatedBy();
    return new TrackingResponse(
        tracking.getId(),
        tracking.getOrder().getId(),
        tracking.getOrder().getOrderNumber(),
        tracking.getPart(),
        tracking.getStatus(),
        tracking.getDescription(),
        user == null || !withName ? null : user.getFullName(),
        tracking.getActorRole(),
        tracking.getTimestamp()
    );
  }
}
