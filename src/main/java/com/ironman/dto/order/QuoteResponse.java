package com.ironman.dto.order;

import com.ironman.dto.money.CreditResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What it will cost, before the last button.
 *
 * @param lines        in the order in which they were asked
 * @param sameDayCharge a part of this total, because the clothes shall come back on the day of the pickup
 * @param creditAmount what the credits take off
 * @param creditLost   a credit is good for one order, so this rest of it would be gone
 * @param credits      everything the customer can use today
 * @param sameDay      what the shop offers for the day of the pickup. Empty: nothing at the moment
 */
public record QuoteResponse(
    List<Line> lines,
    BigDecimal servicesTotal,
    BigDecimal deliveryCharge,
    BigDecimal freeDeliveryFrom,
    BigDecimal sameDayCharge,
    BigDecimal discountAmount,
    String couponCode,
    BigDecimal creditAmount,
    BigDecimal creditLost,
    List<CreditResponse> credits,
    BigDecimal total,
    int serviceDays,
    LocalDate earliestReturnDay,
    SameDay sameDay
) {
  /**
   * @param hours  so many lie between the pickup and the return. Empty: not possible with these clothes
   * @param charge what it costs on top for these clothes
   * @param never  services in it that never come back on the same day
   */
  public record SameDay(Integer hours, BigDecimal charge, List<String> never) {}

  public record Line(
      UUID clothingTypeId,
      String clothingTypeName,
      UUID serviceCategoryId,
      String serviceCategoryName,
      int quantity,
      BigDecimal unitPrice,
      BigDecimal subtotal
  ) {}
}
