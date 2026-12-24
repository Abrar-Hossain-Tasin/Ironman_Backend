package com.ironman.dto.shop;

import java.util.List;
import java.util.UUID;

/** Everything that is in the shop, what has to leave first stands on top. */
public record BoardResponse(List<ShopOrderResponse> orders, List<Ironer> ironers) {
  /** @param pieces so many are with this ironer now */
  public record Ironer(UUID id, String name, int pieces) {}
}
