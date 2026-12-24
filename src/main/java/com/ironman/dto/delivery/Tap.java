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
 */
public record Tap(@NotNull UUID id, @NotNull Instant doneAt, @NotNull Instant sentAt) {

  public Instant when() {
    return corrected(doneAt);
  }

  /** The clock of a phone can be wrong. So only the time that has passed since then counts, and nothing lies in the future. */
  public Instant corrected(Instant byThePhone) {
    var ago = Duration.between(byThePhone, sentAt);
    return ago.isNegative() ? Instant.now() : Instant.now().minus(ago);
  }
}
