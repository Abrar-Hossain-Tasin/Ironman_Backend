package com.ironman.dto.order;

import com.ironman.model.OrderTracking;
import java.time.Instant;

/** One step, for somebody without a sign-in: no names, no address, no reason. */
public record PublicTrackingResponse(String status, String statusLabel, Instant timestamp) {
  public static PublicTrackingResponse from(OrderTracking tracking) {
    return new PublicTrackingResponse(tracking.getStatus(), tracking.getStatusLabel(), tracking.getTimestamp());
  }
}
