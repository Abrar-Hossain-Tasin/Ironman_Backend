package com.ironman.dto.claim;

import com.ironman.dto.money.CashOfficeResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Everything that waits for the owner, on one page.
 *
 * @param cash whose envelopes had too little in them, and it is not cleared yet
 */
public record DecisionsResponse(List<PayLater> payLater, List<IssueResponse> claims, List<PayCutResponse> cuts, List<CashOfficeResponse.Man> cash) {
  /** @param due what the customer still has to pay */
  public record PayLater(UUID orderId, String orderNumber, String customer, String phone, BigDecimal due, String question, String askedBy, Instant askedAt) {}
}
