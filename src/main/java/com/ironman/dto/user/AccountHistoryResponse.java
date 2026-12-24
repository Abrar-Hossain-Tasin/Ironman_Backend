package com.ironman.dto.user;

import java.time.Instant;
import java.util.List;

/** The newest first. */
public record AccountHistoryResponse(List<SignIn> signIns, List<Change> changes) {

  /** @param endedAt empty, if this phone or browser is still signed in */
  public record SignIn(String device, Instant startedAt, Instant lastUsedAt, Instant endedAt, String endReason) {}

  /** @param changedBy the name of the person */
  public record Change(Instant changedAt, String changedBy, String what, String oldValue, String newValue, String reason) {}
}
