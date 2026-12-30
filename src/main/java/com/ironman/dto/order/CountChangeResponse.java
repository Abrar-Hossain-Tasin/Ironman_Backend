package com.ironman.dto.order;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * What the office can still change about the count, with the customer's yes in a call.
 *
 * @param whyNot  empty: it can be changed
 * @param canAdd  clothes of another kind or with another service can be added
 */
public record CountChangeResponse(String whyNot, boolean canAdd, List<Line> lines) {
  /**
   * @param now     so many count today
   * @param least   the others were looked at already, or the work on them has begun
   * @param canGrow the work on this line has not begun
   */
  public record Line(UUID itemId, String clothing, String service, String notes, int now, int least, boolean canGrow, BigDecimal unitPrice) {}

  public record Total(int pieces, BigDecimal total) {}
}
