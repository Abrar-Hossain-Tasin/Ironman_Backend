package com.ironman.dto.payment;

import com.ironman.model.LaundryOrder;
import com.ironman.model.PaidWith;
import com.ironman.model.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Money from a customer, with the names of both.
 *
 * @param note why it was struck out, or what the person who typed it wrote
 */
public record PaymentResponse(
    UUID id,
    UUID orderId,
    String orderNumber,
    String customer,
    PaidWith method,
    BigDecimal amount,
    PaymentState state,
    String paidBy,
    String collectedBy,
    String transactionId,
    String payerPhone,
    Instant collectedAt,
    String checkedBy,
    Instant checkedAt,
    String note
) {
  public static PaymentResponse from(Payment payment) {
    LaundryOrder order = payment.getOrder();
    return new PaymentResponse(payment.getId(), order.getId(), order.getOrderNumber(), order.getCustomer().getFullName(),
        payment.getMethod(), payment.getAmount(), stateOf(payment), payment.getPaidByName(), payment.getCollectedBy().getFullName(),
        payment.getPaymentReference(), payment.getPayerPhone(), payment.getCollectedAt(),
        payment.getVerifiedBy() == null ? null : payment.getVerifiedBy().getFullName(), payment.getVerifiedAt(),
        payment.getStruckReason() != null ? payment.getStruckReason() : payment.getToCheck() != null ? payment.getToCheck() : payment.getNotes());
  }

  private static PaymentState stateOf(Payment payment) {
    if (payment.getStruckAt() != null) {
      return PaymentState.struck_out;
    }
    if (payment.getMethod() == PaidWith.cash && payment.getToCheck() != null && payment.getVerifiedAt() == null) {
      return PaymentState.to_check;
    }
    if (payment.getMethod() == PaidWith.cash || Boolean.TRUE.equals(payment.getBkashFound())) {
      return PaymentState.received;
    }
    return payment.getBkashFound() == null ? PaymentState.to_check : PaymentState.not_found;
  }
}
