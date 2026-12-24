package com.ironman.dto.shop;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What one ironer has done.
 *
 * @param pieces      they are paid
 * @param sentBack    by the ironer's own fault, so these ironings are not paid
 * @param amount      empty for people who may not see the pay
 * @param withoutRate so many pieces have no rate yet
 */
public record IroningCountResponse(UUID ironerId, String ironer, long pieces, long sentBack, BigDecimal amount, long withoutRate, List<Day> days) {
  public record Day(LocalDate day, long pieces, long sentBack, BigDecimal amount) {}

  /**
   * One line of the notebook.
   *
   * @param struck why it does not count any more
   */
  public record Check(long id, Instant at, String orderNumber, Integer tag, String clothing, boolean accepted, String reason, Boolean atFault, String checkedBy,
                      String struck) {}
}
