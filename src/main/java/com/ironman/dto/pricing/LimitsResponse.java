package com.ironman.dto.pricing;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What the shop can finish, for the shift lead.
 *
 * @param usualLimit   pieces for a day that nobody has changed
 * @param weeklyDayOff 0 is Sunday. Empty: open every day
 */
public record LimitsResponse(List<Day> days, List<Service> services, int usualLimit, Integer weeklyDayOff, List<ChangeResponse> changes) {

  /**
   * @param limit  so many pieces can come back on this day
   * @param pieces so many are promised already. It can be more than the limit, if the limit was made smaller later
   * @param visits pickups and returns
   */
  public record Day(LocalDate day, boolean open, String note, int limit, long pieces, long visits) {}

  public record Service(UUID id, String name, int days) {}
}
