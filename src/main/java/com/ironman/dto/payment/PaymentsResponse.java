package com.ironman.dto.payment;

import com.ironman.model.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * @param toCheck all bKash numbers that nobody has looked up yet, whatever the days are
 * @param refused the same numbers, if somebody has looked them up before and has not found them. The newest first
 * @param cash    and the next one: what came in on these days
 */
public record PaymentsResponse(List<PaymentResponse> toCheck, List<Refused> refused, List<PaymentResponse> payments, BigDecimal cash, BigDecimal bkash) {
  public record Refused(String transactionId, String orderNumber, String by, Instant at) {
    public static Refused from(Payment payment) {
      return new Refused(payment.getPaymentReference(), payment.getOrder().getOrderNumber(), payment.getVerifiedBy().getFullName(), payment.getVerifiedAt());
    }
  }
}
