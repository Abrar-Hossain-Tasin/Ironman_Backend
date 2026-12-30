package com.ironman.repository;

import com.ironman.model.PieceCount;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PieceCountRepository extends JpaRepository<PieceCount, UUID> {

  /** The bags that this person has opened and counted since then, the last one first. */
  @Query("""
      select c from PieceCount c join fetch c.order where c.countedBy.id = ?1 and c.kind = com.ironman.model.CountKind.shop
      and c.struckAt is null and c.countedAt > ?2 order by c.countedAt desc""")
  List<PieceCount> findOpenedBy(UUID person, Instant since);
}
