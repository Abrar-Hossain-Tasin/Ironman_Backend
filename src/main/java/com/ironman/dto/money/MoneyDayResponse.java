package com.ironman.dto.money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Money of one day on one screen, for the owner.
 *
 * @param closed     false: the figures are not checked yet
 * @param cash       taken in
 * @param bkash      taken in, with the numbers that nobody has checked
 * @param notChecked the part of bkash that nobody has looked up yet
 * @param left       taken in, less refunds and expenses. Before salaries and rent, so it is not the profit
 * @param due        what customers still owe now
 * @param places     where the money is now
 * @param openDays   earlier days that nobody has closed
 */
public record MoneyDayResponse(LocalDate day, boolean closed, BigDecimal cash, BigDecimal bkash, BigDecimal notChecked, BigDecimal refunds, BigDecimal wages, BigDecimal spent,
                               BigDecimal left, List<Due> due, List<PlaceResponse> places, List<EnvelopeResponse> envelopes, List<CashOfficeResponse.Man> men,
                               List<ExpenseResponse> expenses, List<RefundResponse> refundList, List<CreditResponse> credits, List<LocalDate> openDays) {

  /** @param state "brought", "later" or "in_work" */
  public record Due(String state, long orders, BigDecimal amount) {}
}
