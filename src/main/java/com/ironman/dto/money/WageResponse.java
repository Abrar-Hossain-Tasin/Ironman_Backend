package com.ironman.dto.money;

import com.ironman.dto.user.RoleName;
import com.ironman.model.Expense;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One person and the chosen days.
 *
 * @param pieces      ironers only: pieces that the packer accepted
 * @param earned      ironers only: these pieces times their rates
 * @param withoutRate so many pieces have no rate yet
 * @param cut         what the owner decided in these days to cut from the pay
 * @param left        ironers only: what is not paid yet, without the cut
 * @param paid        what was paid for days that touch the chosen ones
 */
public record WageResponse(UUID personId, String name, List<RoleName> roles, Long pieces, BigDecimal earned, long withoutRate, BigDecimal cut, BigDecimal left, List<Paid> paid) {

  /**
   * @param receivedAt  the person says: I got it
   * @param notReceived the person says: I did not get it
   */
  public record Paid(UUID id, LocalDate from, LocalDate until, BigDecimal amount, Instant at, String paidBy, Instant receivedAt, String notReceived) {
    public static Paid from(Expense wage) {
      return new Paid(wage.getId(), wage.getPeriodFrom(), wage.getPeriodTo(), wage.getAmount(), wage.getPaidAt(), wage.getPaidBy().getFullName(),
          wage.getReceivedAt(), wage.getNotReceived());
    }
  }
}
