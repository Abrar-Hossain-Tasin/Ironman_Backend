package com.ironman.dto.order;

import com.ironman.model.OrderTracking;
import com.ironman.model.PartKind;
import java.time.Instant;

/** One step, for somebody without a sign-in: no names, no address, no reason. */
public record PublicTrackingResponse(PartKind part, String status, Instant timestamp) {
  public static PublicTrackingResponse from(OrderTracking tracking) {
    return new PublicTrackingResponse(tracking.getPart(), tracking.getStatus(), tracking.getTimestamp());
  }
}
