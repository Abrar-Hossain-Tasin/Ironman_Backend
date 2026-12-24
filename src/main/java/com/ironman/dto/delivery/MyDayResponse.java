package com.ironman.dto.delivery;

import com.ironman.model.LaundryOrder;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The list of a delivery man for one day.
 *
 * @param stops in the order of the windows and areas. For today, what is left over from the days before comes first
 * @param bags  collected, and not yet given to the shop
 */
public record MyDayResponse(LocalDate day, List<DoorStopResponse> stops, List<Bag> bags) {

  public record Bag(UUID orderId, String orderNumber, String bagNumber, int bagCount, int pieces) {
    public static Bag from(LaundryOrder order) {
      return new Bag(order.getId(), order.getOrderNumber(), order.getBagNumber(), order.getBagCount(), order.pieceCount());
    }
  }
}
