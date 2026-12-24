package com.ironman.dto.money;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** @param toGiveBack orders for which more was paid than they cost */
public record RefundsResponse(List<ToGiveBack> toGiveBack, List<RefundResponse> refunds, List<CreditResponse> credits) {

  /**
   * @param amount too much
   * @param bkash  the phone that paid with bKash, if it is known
   */
  public record ToGiveBack(UUID orderId, String orderNumber, String customer, String phone, BigDecimal amount, boolean cancelled, String bkash) {}
}
