package com.ironman.dto.money;

import java.math.BigDecimal;
import java.util.List;

/** What went back to the customer for one order, and the credits for it. */
public record BackResponse(List<RefundResponse> refunds, List<CreditResponse> credits, CreditLimit creditLimit) {
  /** Only for somebody in the office who has one: the most for an order, and what is left of it for this one. */
  public record CreditLimit(BigDecimal most, BigDecimal left) {}
}
