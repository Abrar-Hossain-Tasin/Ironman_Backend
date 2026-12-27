package com.ironman.dto.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What is empty stays as it is.
 *
 * @param customersWish the office moves a return that was promised for the day of the pickup, and the customer wants it later.
 *                      Empty: it is because of the shop, and the extra price goes off
 */
public record RescheduleRequest(
    @Valid Visit pickup,
    @Valid Visit delivery,
    @Size(max = 300) String reason,
    Boolean customersWish
) {
  /**
   * @param addressId another address of the customer
   * @param cost      what the page said about the price of one more trip. Empty: nothing
   * @param free      the office lets the customer off the price of this trip. Nobody else can
   */
  public record Visit(LocalDate day, Integer windowId, UUID addressId, BigDecimal cost, Boolean free) {}
}
