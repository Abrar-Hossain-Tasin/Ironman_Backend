package com.ironman.dto.delivery;

import com.ironman.model.LaundryOrder;
import com.ironman.model.PhoneAction;
import com.ironman.model.Piece;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The list of a delivery man for one day.
 *
 * @param stops in the order of the windows and areas. For today, what is left over from the days before comes first
 * @param bags  collected, and not yet given to the shop. Also what he collected without internet for a visit that did not fit any more
 * @param back  parcels that nobody took. They go back to the shop on the same evening
 */
public record MyDayResponse(LocalDate day, List<DoorStopResponse> stops, List<Bag> bags, List<Parcel> back) {

  /** @param apart the order knows nothing of this bag, for example because it was cancelled meanwhile. The office has it on its list */
  public record Bag(UUID orderId, String orderNumber, String bagNumber, int bagCount, int pieces, boolean apart) {
    public static Bag from(LaundryOrder order) {
      return new Bag(order.getId(), order.getOrderNumber(), order.getBagNumber(), order.getBagCount(), order.pieceCount(), false);
    }

    /** What the phone sent. */
    public static Bag from(PhoneAction kept) {
      Map<String, Object> typed = kept.getInput();
      return new Bag(kept.getOrder().getId(), kept.getOrder().getOrderNumber(), String.valueOf(typed.get("bagNumber")),
          typed.get("bagCount") instanceof Number bags ? bags.intValue() : 1, quantities(typed.get("lines")) + quantities(typed.get("more")), true);
    }

    private static int quantities(Object lines) {
      return lines instanceof List<?> list ? list.stream().mapToInt(line -> line instanceof Map<?, ?> one && one.get("quantity") instanceof Number number ? number.intValue() : 0).sum() : 0;
    }
  }

  public record Parcel(UUID orderId, String orderNumber, int pieces) {
    public static Parcel from(LaundryOrder order) {
      return new Parcel(order.getId(), order.getOrderNumber(), (int) order.getPieces().stream().filter(Piece::isHere).count());
    }
  }
}
