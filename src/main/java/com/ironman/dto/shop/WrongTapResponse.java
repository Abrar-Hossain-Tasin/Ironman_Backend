package com.ironman.dto.shop;

import com.ironman.model.LaundryOrder;
import com.ironman.model.Piece;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * A bag that came in, or a single piece that was done or sent back, a moment ago. Until then a wrong tap can be taken back.
 *
 * @param id       of the piece, or of the order for a bag
 * @param bag      the number of the bag. Empty for a piece
 * @param tag      and clothing: empty for a bag
 * @param until    so long
 */
public record WrongTapResponse(UUID id, String orderNumber, String bag, Integer tag, String clothing, Instant until) {
  /** As long as the washer, the ironer and the packer have for a whole order. */
  public static final Duration WRONG_TAP = Duration.ofMinutes(10);

  public static WrongTapResponse of(LaundryOrder order, Instant tapped) {
    return new WrongTapResponse(order.getId(), order.getOrderNumber(), order.getBagNumber(), null, null, tapped.plus(WRONG_TAP));
  }

  public static WrongTapResponse of(Piece piece, Instant tapped) {
    return new WrongTapResponse(piece.getId(), piece.getOrder().getOrderNumber(), null, piece.getTagNumber(), piece.getItem().getClothingType().getName(), tapped.plus(WRONG_TAP));
  }
}
