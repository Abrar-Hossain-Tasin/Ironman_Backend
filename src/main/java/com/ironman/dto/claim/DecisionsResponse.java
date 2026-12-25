package com.ironman.dto.claim;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Everything that waits for the owner, on one page. */
public record DecisionsResponse(List<PayLater> payLater, List<IssueResponse> claims, List<PayCutResponse> cuts) {
  /** @param due what the customer still has to pay */
  public record PayLater(UUID orderId, String orderNumber, String customer, String phone, BigDecimal due, String question, String askedBy, Instant askedAt) {}
}
