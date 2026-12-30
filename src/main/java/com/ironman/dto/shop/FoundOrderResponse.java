package com.ironman.dto.shop;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;

/**
 * The answer to "Where is this order?".
 *
 * @param places where its pieces are now, and with whom. Empty before the pickup and after the return
 */
public record FoundOrderResponse(@JsonUnwrapped ShopOrderResponse.Heading order, List<At> places) {
  /**
   * @param place  as the database names it, see {@link PlacesResponse.Place}
   * @param person who has them, or had them last. Empty where nobody in particular has them
   */
  public record At(String place, String person, long pieces) {}
}
