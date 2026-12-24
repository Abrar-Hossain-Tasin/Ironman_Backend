package com.ironman.dto.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

/** What is empty stays as it is. */
public record RescheduleRequest(
    @Valid Visit pickup,
    @Valid Visit delivery,
    @Size(max = 300) String reason
) {
  /** @param addressId another address of the customer */
  public record Visit(LocalDate day, Integer windowId, UUID addressId) {}
}
