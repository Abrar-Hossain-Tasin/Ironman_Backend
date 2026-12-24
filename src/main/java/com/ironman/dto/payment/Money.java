package com.ironman.dto.payment;

import java.math.BigDecimal;

/**
 * What was paid for an order, and what is still due.
 *
 * @param notChecked bKash that nobody has looked up yet. It is a part of what was paid
 * @param due        less than zero: the customer gets something back
 * @param dueNow     the same without missing pieces. Nobody pays at the door for what is not in the parcel
 */
public record Money(BigDecimal paid, BigDecimal notChecked, BigDecimal refunded, BigDecimal due, BigDecimal dueNow) {}
