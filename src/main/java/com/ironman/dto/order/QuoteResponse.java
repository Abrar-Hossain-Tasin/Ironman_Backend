package com.ironman.dto.order;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What it will cost, before the last button.
 *
 * @param lines in the order in which they were asked
 */
public record QuoteResponse(
    List<Line> lines,
    BigDecimal servicesTotal,
    BigDecimal deliveryCharge,
    BigDecimal freeDeliveryFrom,
    BigDecimal discountAmount,
    String couponCode,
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
