package com.ironman.dto.location;

import com.ironman.model.GapReason;
import com.ironman.model.StopKind;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Where one delivery man was on one day. */
public record WayResponse(UUID deliveryManId, String deliveryManName, List<Point> points, List<Stay> stays, List<Gap> gaps) {
  public record Point(BigDecimal latitude, BigDecimal longitude, Instant at) {}

  /** @param visit empty: none of his visits of this day was there */
  public record Stay(BigDecimal latitude, BigDecimal longitude, Instant from, Instant until, long minutes, Visit visit) {}

  public record Visit(UUID orderId, String orderNumber, StopKind kind, String area) {}

  public record Gap(Instant from, Instant until, long minutes, GapReason reason) {}
}
