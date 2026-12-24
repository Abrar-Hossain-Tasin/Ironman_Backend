package com.ironman.dto.payment;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param toCheck all bKash numbers that nobody has looked up yet, whatever the days are
 * @param cash    and the next one: what came in on these days
 */
public record PaymentsResponse(List<PaymentResponse> toCheck, List<PaymentResponse> payments, BigDecimal cash, BigDecimal bkash) {}
