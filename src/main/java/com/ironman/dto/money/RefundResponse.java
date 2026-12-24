package com.ironman.dto.money;

import com.ironman.model.PaidWith;
import com.ironman.model.Refund;
import com.ironman.model.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * @param proof  the number of bKash, or who signed for the cash
 * @param struck why it does not count any more
 */
public record RefundResponse(UUID id, UUID orderId, String orderNumber, String customer, BigDecimal amount, PaidWith method, RefundStatus status, String proof,
                             String reason, String paidBy, Instant at, String struck) {
  public static RefundResponse from(Refund one) {
    return new RefundResponse(one.getId(), one.getOrder().getId(), one.getOrder().getOrderNumber(), one.getOrder().getCustomer().getFullName(), one.getAmount(), one.getMethod(),
        one.getStatus(), one.getMethod() == PaidWith.bkash ? one.getTransactionReference() : one.getSignedByName(), one.getReason(),
        one.getProcessedBy() == null ? null : one.getProcessedBy().getFullName(), one.getProcessedAt() == null ? one.getRequestedAt() : one.getProcessedAt(), one.getStruckReason());
  }
}
