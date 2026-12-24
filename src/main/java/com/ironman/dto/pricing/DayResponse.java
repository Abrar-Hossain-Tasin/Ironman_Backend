package com.ironman.dto.pricing;

import java.time.LocalDate;
import java.util.List;

/**
 * A day of the shop and the room that is left.
 *
 * @param piecesLeft so many pieces can still be promised for this return day
 * @param windows    empty on a closed day. Today only the ones that have not begun
 */
public record DayResponse(LocalDate day, boolean open, String note, long piecesLeft, List<Window> windows) {

  /** @param left so many visits still fit, pickups and deliveries together */
  public record Window(int id, String startsAt, String endsAt, long left) {}
}
