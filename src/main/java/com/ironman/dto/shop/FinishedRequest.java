package com.ironman.dto.shop;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/** How far an order is that the customer wants to cancel. Every line, also the ones where nothing is done. */
public record FinishedRequest(@NotNull List<@Valid Line> lines) {
  /** @param washed washed, but not ironed */
  public record Line(@NotNull UUID itemId, @Min(0) int finished, @Min(0) int washed) {}
}
