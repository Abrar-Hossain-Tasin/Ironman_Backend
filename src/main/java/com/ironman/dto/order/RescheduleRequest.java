package com.ironman.dto.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** What is empty stays as it is. */
public record RescheduleRequest(
    @Valid Visit pickup,
    @Valid Visit delivery,
    @Size(max = 300) String reason
) {
  /**
   * @param addressId another address of the customer
   * @param cost      what the page said about the price of one more trip. Empty: nothing
   */
  public record Visit(LocalDate day, Integer windowId, UUID addressId, BigDecimal cost) {}
}
