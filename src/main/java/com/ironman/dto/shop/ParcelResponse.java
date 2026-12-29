package com.ironman.dto.shop;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A packed order. The packer sees no address and no price, only what the delivery man has to take.
 *
 * @param out          with the delivery man
 * @param needsNewTime somebody was at the door and it did not work out. The customer has to choose a new time
 * @param bagCount     how many went out. Empty while it is in the shop
 * @param sameDay      it was promised for the day of the pickup
 * @param missing      what belongs to the order and nobody finds. The parcel leaves without it
 */
public record ParcelResponse(
    UUID orderId,
    String orderNumber,
    boolean out,
    boolean needsNewTime,
    int pieces,
    LocalDate day,
    String startsAt,
    String endsAt,
    String deliveryMan,
    BigDecimal due,
    boolean payLater,
    Integer bagCount,
    boolean sameDay,
    List<Missing> missing
) {
  /** @param tag empty if it was never in the bag */
  public record Missing(Integer tag, String clothing) {}
}
