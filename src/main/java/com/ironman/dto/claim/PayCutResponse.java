package com.ironman.dto.claim;

import com.ironman.config.ShopTime;
import com.ironman.model.PayCut;
import com.ironman.model.Piece;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * @param about  the piece with its order, or the day of the envelope
 * @param answer of the worker. Without it nothing can be decided
 * @param cut    empty: not decided yet. 0: nothing is cut
 */
public record PayCutResponse(UUID id, UUID workerId, String worker, UUID orderId, String about, BigDecimal loss, String record, String openedBy, Instant shownAt,
                             String answer, Instant answeredAt, BigDecimal cut, String decision, String decidedBy, Instant decidedAt) {
  public static PayCutResponse from(PayCut one) {
    Piece piece = one.getPiece();
    return new PayCutResponse(one.getId(), one.getWorker().getId(), one.getWorker().getFullName(), piece == null ? null : piece.getOrder().getId(),
        piece == null ? "Money of " + ShopTime.text(one.getEnvelope().getBusinessDay())
            : piece.getItem().getClothingType().getName() + ", " + piece.getItem().getServiceCategory().getName() + ", " + piece.getOrder().getOrderNumber(),
        one.getLossAmount(), one.getRecord(), one.getOpenedBy().getFullName(), one.getShownAt(), one.getWorkerAnswer(), one.getAnsweredAt(),
        one.getDecision() == null ? null : one.getCutAmount(), one.getDecisionText(), one.getDecidedBy() == null ? null : one.getDecidedBy().getFullName(), one.getDecidedAt());
  }
}
