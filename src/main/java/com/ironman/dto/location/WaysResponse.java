package com.ironman.dto.location;

import com.ironman.dto.pricing.ChangeResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One working day of all delivery men, and the rule for it.
 *
 * @param firstDay older ones are deleted
 */
public record WaysResponse(Rule rule, LocalDate day, LocalDate firstDay, List<Man> men, List<ChangeResponse> changes) {
  public record Rule(boolean customersSee, boolean following, String from, String until, int standingMinutes) {}

  /**
   * @param lastSeenAt  empty: nothing came on this day
   * @param idleMinutes stood somewhere without a visit there
   * @param gapMinutes  nobody knows where he was
   */
  public record Man(UUID id, String name, Instant lastSeenAt, long idleMinutes, long gapMinutes) {}
}
