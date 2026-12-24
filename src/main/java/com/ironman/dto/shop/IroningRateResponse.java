package com.ironman.dto.shop;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** @param rate empty: the owner has not set one yet */
public record IroningRateResponse(UUID clothingTypeId, String clothing, BigDecimal rate, Instant since, List<Old> before) {
  public record Old(BigDecimal rate, Instant from, Instant until, String setBy, String reason) {}
}
