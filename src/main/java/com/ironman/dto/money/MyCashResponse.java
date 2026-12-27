package com.ironman.dto.money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What a delivery man should have in the pocket now.
 *
 * @param expected everything together
 * @param change   what he got to give change
 * @param before   open from earlier envelopes. Less than zero: there was too much in them
 * @param given    who gave the change, and when
 * @param lines    order by order, the newest first
 * @param removed  what the office has taken off since the last envelope, so no amount disappears without a word
 */
public record MyCashResponse(BigDecimal expected, BigDecimal change, BigDecimal before, List<TransferResponse> given, List<Line> lines, List<Removed> removed, List<EnvelopeResponse> envelopes) {

  /** @param toCheck the office still has to look at it */
  public record Line(UUID orderId, String orderNumber, String paidBy, BigDecimal amount, Instant at, boolean toCheck) {}

  public record Removed(UUID orderId, String orderNumber, BigDecimal amount, Instant at, String reason) {}
}
