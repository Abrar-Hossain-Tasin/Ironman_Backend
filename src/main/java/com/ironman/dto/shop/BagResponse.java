package com.ironman.dto.shop;

import com.ironman.model.LaundryOrder;
import com.ironman.model.StopKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A bag that is on its way to the shop. The shop floor sees no address and no price.
 *
 * @param sameDay it shall go back today, so it is opened first
 */
public record BagResponse(UUID orderId, String orderNumber, String bagNumber, int bagCount, int pieces, LocalDate promisedDay,
                          String deliveryMan, Instant collectedAt, boolean sameDay) {
  public static BagResponse from(LaundryOrder order) {
    return new BagResponse(order.getId(), order.getOrderNumber(), order.getBagNumber(), order.getBagCount(), order.pieceCount(),
        order.getPromisedDay(), order.visit(StopKind.pickup).getDeliveryMan().getFullName(), order.getPickedUpAt(), order.sameDayIsOpen());
  }
}
