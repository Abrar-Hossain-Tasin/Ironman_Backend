package com.ironman.dto.money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The page of the accounts admin: what is still to count and to close, and who has what.
 *
 * @param days        days with money that are not closed yet, the oldest first. Today is the last one
 * @param usualChange what a delivery man normally gets in the morning
 */
public record CashOfficeResponse(List<DayToClose> days, List<PlaceResponse> places, List<Man> men, BigDecimal usualChange, List<TransferResponse> transfers) {

  /**
   * @param withoutEnvelope cash or change that is in nobody's envelope yet
   * @param stillOpen       what has to be done before the day can be closed, in words
   */
  public record DayToClose(LocalDate day, List<EnvelopeResponse> envelopes, List<Without> withoutEnvelope, long bkashToCheck, List<String> stillOpen, boolean canClose) {}

  public record Without(UUID manId, String man, BigDecimal amount) {}

  /** @param before open from earlier envelopes that were counted. The owner can take it off the name */
  public record Man(UUID id, String name, BigDecimal onName, BigDecimal change, BigDecimal before) {}
}
