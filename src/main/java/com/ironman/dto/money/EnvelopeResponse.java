package com.ironman.dto.money;

import com.ironman.model.CashEnvelope;
import com.ironman.model.HandedTo;
import com.ironman.model.User;
import com.ironman.repository.CashEnvelopeRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What a delivery man handed in, and what was in it. After the count this is the receipt.
 *
 * @param expected   what stood on the name, with what a phone reported later
 * @param before     the part of it that was open from earlier envelopes
 * @param amount     what was written on it
 * @param difference counted less expected. Empty before the count
 * @param red        another amount than expected, and nobody has explained it
 * @param corrected the count was typed wrong first
 * @param answer     what the delivery man says about the difference
 */
public record EnvelopeResponse(UUID id, UUID manId, String man, LocalDate day, Instant closedAt, BigDecimal expected, BigDecimal before, BigDecimal amount,
                               HandedTo handedTo, String note, BigDecimal counted, String countedBy, Instant countedAt, BigDecimal difference, boolean red,
                               String explanation, String explainedBy, String answer, Corrected corrected) {

  /** @param first what was typed before */
  public record Corrected(BigDecimal first, String by, Instant at, String reason) {}

  public static EnvelopeResponse from(CashEnvelope one, CashEnvelopeRepository.Result result) {
    return new EnvelopeResponse(one.getId(), one.getDeliveryMan().getId(), one.getDeliveryMan().getFullName(), one.getBusinessDay(), one.getClosedAt(),
        result.getExpected(), one.getCarriedAmount(), one.getAmount(), one.getHandedTo(), one.getNote(), one.getCountedAmount(), name(one.getCountedBy()),
        one.getCountedAt(), result.getDifference(), result.getRed(), one.getExplanation(), name(one.getExplainedBy()), one.getAnswer(),
        one.getRecountedAt() == null ? null : new Corrected(one.getFirstCounted(), name(one.getRecountedBy()), one.getRecountedAt(), one.getRecountedReason()));
  }

  private static String name(User user) {
    return user == null ? null : user.getFullName();
  }
}
