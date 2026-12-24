package com.ironman.dto.shop;

import java.util.List;
import java.util.UUID;

/** Where every piece is that was collected and is not yet returned. All places together are the total. */
public record PlacesResponse(long total, List<Place> places) {
  /**
   * @param place  as the database names it, for example with_delivery_man_to_shop
   * @param person who has it, or had it last
   */
  public record Place(String place, UUID personId, String person, long pieces, List<Order> orders) {}

  /** @param what the cloth types */
  public record Order(UUID id, String number, long pieces, String what) {}
}
