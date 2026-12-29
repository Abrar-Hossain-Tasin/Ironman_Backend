package com.ironman.dto.shop;

import com.ironman.dto.money.WageResponse;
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
 * @param lines       how the money comes together: one line for each cloth type and rate. Empty for people who may not see the pay
 * @param paid        the last wages, only in the own count
 * @param atThePacker ironed, and not checked yet. They count when they are good
 */
public record IroningCountResponse(UUID ironerId, String ironer, long pieces, long sentBack, BigDecimal amount, long withoutRate, long atThePacker, List<Day> days, List<Line> lines,
                                   List<WageResponse.Paid> paid) {
  public record Day(LocalDate day, long pieces, long sentBack, BigDecimal amount) {}

  /** @param rate for one piece. Empty: the owner has not set one yet */
  public record Line(String clothing, long pieces, BigDecimal rate, BigDecimal amount) {}

  /**
   * One line of the notebook.
   *
   * @param amount what is paid for it. Empty without a rate, and for people who may not see the pay
   * @param struck why it does not count any more
   */
  public record Check(long id, Instant at, String orderNumber, Integer tag, String clothing, boolean accepted, String reason, Boolean atFault, String checkedBy,
                      BigDecimal amount, String struck) {}
}
