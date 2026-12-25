package com.ironman.service;

import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PieceRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** A piece that nobody has found for 48 hours counts as lost. */
@Slf4j
@Component
@RequiredArgsConstructor
public class LostPieces {
  private static final Duration LOOKING = Duration.ofHours(48);

  private final PieceRepository pieceRepository;
  private final LaundryOrderRepository orderRepository;
  private final IssueService issueService;
  private final TransactionTemplate transaction;

  @Scheduled(cron = "0 15 * * * *", zone = "${app.timezone}")
  public void run() {
    for (UUID id : pieceRepository.findMissingSince(Instant.now().minus(LOOKING))) {
      try {
        isLost(id);
      } catch (RuntimeException ex) {
        // Found in this moment. If not, the next hour looks again
        log.warn("Piece {} is still missing: {}", id, ex.getClass().getSimpleName());
      }
    }
  }

  public void isLost(UUID id) {
    transaction.executeWithoutResult(work -> orderRepository.findIdOfPiece(id).flatMap(orderRepository::findForUpdate)
        .flatMap(order -> order.getPieces().stream().filter(piece -> piece.getId().equals(id) && piece.getMark() == PieceMark.missing).findFirst())
        .filter((Piece piece) -> !piece.getMissingSince().isAfter(Instant.now().minus(LOOKING))).ifPresent(issueService::countsAsLost));
  }
}
