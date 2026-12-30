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
 * @param cashIsWith who has the cash now, or where it is. Only for cash
 * @param note why it was struck out, or what the person who typed it wrote
 * @param struckBy and the time: who struck it out. Only for the office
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
    String cashIsWith,
    String note,
    String struckBy,
    Instant struckAt
) {
  public static PaymentResponse from(Payment payment) {
    return from(payment, true);
  }

  public static PaymentResponse from(Payment payment, boolean forOffice) {
    boolean saysWho = forOffice && payment.getStruckAt() != null;
    LaundryOrder order = payment.getOrder();
    return new PaymentResponse(payment.getId(), order.getId(), order.getOrderNumber(), order.getCustomer().getFullName(),
        payment.getMethod(), payment.getAmount(), stateOf(payment), payment.getPaidByName(), payment.getCollectedBy().getFullName(),
        payment.getPaymentReference(), payment.getPayerPhone(), payment.getCollectedAt(),
        payment.getVerifiedBy() == null ? null : payment.getVerifiedBy().getFullName(), payment.getVerifiedAt(), cashIsWith(payment),
        payment.getStruckReason() != null ? payment.getStruckReason() : payment.getToCheck() != null ? payment.getToCheck() : payment.getNotes(),
        saysWho && payment.getStruckBy() != null ? payment.getStruckBy().getFullName() : null, saysWho ? payment.getStruckAt() : null);
  }

  private static String cashIsWith(Payment payment) {
    if (payment.getMethod() != PaidWith.cash || payment.getStruckAt() != null) {
      return null;
    }
    if (payment.getCashHolder() == null) {
      return "in the shop";
    }
    var envelope = payment.getEnvelope();
    return envelope == null ? "with " + payment.getCashHolder().getFullName()
        : envelope.getCountedAt() == null ? "in the envelope of " + payment.getCashHolder().getFullName() : "in the shop, counted by " + envelope.getCountedBy().getFullName();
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
