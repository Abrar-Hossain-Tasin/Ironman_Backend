package com.ironman.dto.delivery;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Comes with every action of a delivery man.
 *
 * @param id     made on the phone, the same one with every retry
 * @param doneAt the moment of the tap, and
 * @param sentAt the moment of sending, both by the clock of the phone
 * @param late   the phone had no internet and told him that it is saved. So nobody at the door can correct it any more
 */
public record Tap(@NotNull UUID id, @NotNull Instant doneAt, @NotNull Instant sentAt, Boolean late) {

  public boolean cameLate() {
    return Boolean.TRUE.equals(late);
  }

  public Instant when() {
    return corrected(doneAt);
  }

  /** The clock of a phone can be wrong. So only the time that has passed since then counts, and nothing lies in the future. */
  public Instant corrected(Instant byThePhone) {
    var ago = Duration.between(byThePhone, sentAt);
    return ago.isNegative() ? Instant.now() : Instant.now().minus(ago);
  }
}
