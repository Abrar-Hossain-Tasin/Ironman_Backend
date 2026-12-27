package com.ironman.dto.pricing;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What the shop can finish, for the shift lead.
 *
 * @param usualLimit   pieces for a day that nobody has changed
 * @param weeklyDayOff 0 is Sunday. Empty: open every day
 * @param sameDayOn     whether customers can book it at the moment. The accounts admin and the owner switch it
 * @param sameDayPieces so many pieces can come back on the day of their pickup, every day
 */
public record LimitsResponse(List<Day> days, List<Service> services, int usualLimit, Integer weeklyDayOff, boolean sameDayOn, int sameDayPieces,
                             List<ChangeResponse> changes) {

  /**
   * @param limit  so many pieces can come back on this day
   * @param pieces so many are promised already. It can be more than the limit, if the limit was made smaller later
   * @param sameDay so many of them come back on the day of their pickup
   * @param visits pickups and returns
   */
  public record Day(LocalDate day, boolean open, String note, int limit, long pieces, long sameDay, long visits) {}

  /** @param sameDayHours so many hours after the pickup it can come back on the same day. Empty: never */
  public record Service(UUID id, String name, int days, Integer sameDayHours) {}
}
