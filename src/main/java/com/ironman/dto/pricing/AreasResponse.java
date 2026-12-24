package com.ironman.dto.pricing;

import com.ironman.dto.money.StaffName;
import java.util.List;
import java.util.UUID;

/** Where the shop goes to and when, for the office. */
public record AreasResponse(List<Area> areas, List<Window> windows, List<StaffName> men, List<ChangeResponse> changes) {

  /** @param usualMan may be switched off or have another role by now. Then nobody gets the visits by itself */
  public record Area(UUID id, String name, String nameBn, UUID usualManId, String usualMan, boolean served, int displayOrder) {}

  /** @param visits so many fit, pickups and returns together */
  public record Window(int id, String startsAt, String endsAt, int visits, boolean offered) {}
}
