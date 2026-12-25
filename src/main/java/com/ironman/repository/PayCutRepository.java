package com.ironman.repository;

import com.ironman.model.PayCut;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PayCutRepository extends JpaRepository<PayCut, UUID> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select c from PayCut c where c.id = ?1")
  Optional<PayCut> findForUpdate(UUID id);

  List<PayCut> findByWorkerIdOrderByShownAtDesc(UUID worker);

  /** Something is cut, and it was decided in this time. */
  @Query("select c from PayCut c where c.cutAmount > 0 and c.decidedAt >= ?1 and c.decidedAt < ?2")
  List<PayCut> findCutsBetween(Instant from, Instant until);

  /** All that are open, and the ones decided since then. */
  @Query("select c from PayCut c join fetch c.worker where c.decision is null or c.decidedAt >= ?1 order by c.shownAt desc")
  List<PayCut> findOpenOrDecidedSince(Instant since);

  @Query("select count(c) > 0 from PayCut c where c.decision is null and c.worker.id = ?1 and (c.piece.id = ?2 or c.envelope.id = ?3)")
  boolean isOpenFor(UUID worker, UUID piece, UUID envelope);
}
