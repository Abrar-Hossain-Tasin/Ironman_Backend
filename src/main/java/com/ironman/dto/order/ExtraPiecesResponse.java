package com.ironman.dto.order;

import java.math.BigDecimal;
import java.util.List;

/**
 * Pieces that were in the bag, but not in the count at the door. The office asks the customer.
 *
 * @param total the whole bill, if the customer wants them done
 */
public record ExtraPiecesResponse(List<Line> lines, BigDecimal total) {
  public record Line(String clothing, String service, int quantity, BigDecimal unitPrice) {}
}
