package com.ironman.dto.delivery;

import com.ironman.model.LaundryOrder;
import com.ironman.model.Piece;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The list of a delivery man for one day.
 *
 * @param stops in the order of the windows and areas. For today, what is left over from the days before comes first
 * @param bags  collected, and not yet given to the shop
 * @param back  parcels that nobody took. They go back to the shop on the same evening
 */
public record MyDayResponse(LocalDate day, List<DoorStopResponse> stops, List<Bag> bags, List<Parcel> back) {

  public record Bag(UUID orderId, String orderNumber, String bagNumber, int bagCount, int pieces) {
    public static Bag from(LaundryOrder order) {
      return new Bag(order.getId(), order.getOrderNumber(), order.getBagNumber(), order.getBagCount(), order.pieceCount());
    }
  }

  public record Parcel(UUID orderId, String orderNumber, int pieces) {
    public static Parcel from(LaundryOrder order) {
      return new Parcel(order.getId(), order.getOrderNumber(), (int) order.getPieces().stream().filter(Piece::isHere).count());
    }
  }
}
