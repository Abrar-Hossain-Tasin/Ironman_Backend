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
 * @param creditAmount what the credits take off
 * @param creditLost   a credit is good for one order, so this rest of it would be gone
 * @param credits      everything the customer can use today
 */
public record QuoteResponse(
    List<Line> lines,
    BigDecimal servicesTotal,
    BigDecimal deliveryCharge,
    BigDecimal freeDeliveryFrom,
    BigDecimal discountAmount,
    String couponCode,
    BigDecimal creditAmount,
    BigDecimal creditLost,
    List<CreditResponse> credits,
    BigDecimal total,
    int serviceDays,
    LocalDate earliestReturnDay
) {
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
