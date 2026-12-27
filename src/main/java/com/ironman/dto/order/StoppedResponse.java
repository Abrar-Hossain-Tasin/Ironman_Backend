package com.ironman.dto.order;

import com.ironman.model.DoneWhenStopped;
import com.ironman.model.LaundryOrder;
import com.ironman.service.PriceRule.Bill;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * The customer cancelled after the pickup.
 *
 * @param countedAt when the shop wrote down what is finished. Empty: not yet
 * @param services  and the next ones: what it costs if the clothes go back now. Empty before the count
 * @param agreedAt  the customer has seen the cost and said yes
 */
public record StoppedResponse(String reason, String by, Instant at, Instant countedAt, String countedBy, long finished, long washed, long untouched,
                              BigDecimal services, BigDecimal delivery, BigDecimal sameDay, BigDecimal total, Instant agreedAt) {
  public static StoppedResponse from(LaundryOrder order, Bill cost) {
    return order.getStoppedAt() == null ? null : new StoppedResponse(order.getStopReason(), order.getStoppedBy().getFullName(), order.getStoppedAt(),
        order.getStopCountedAt(), order.getStopCountedBy() == null ? null : order.getStopCountedBy().getFullName(),
        pieces(order, DoneWhenStopped.finished), pieces(order, DoneWhenStopped.washed), pieces(order, DoneWhenStopped.nothing),
        cost == null ? null : cost.services(), cost == null ? null : cost.delivery(), cost == null ? null : cost.sameDay(), cost == null ? null : cost.total(), order.getStopAgreedAt());
  }

  private static long pieces(LaundryOrder order, DoneWhenStopped done) {
    return order.getPieces().stream().filter(piece -> piece.getDoneWhenStopped() == done).count();
  }
}
