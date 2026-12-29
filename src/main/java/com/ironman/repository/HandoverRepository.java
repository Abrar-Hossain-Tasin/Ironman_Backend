package com.ironman.repository;

import com.ironman.model.Handover;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface HandoverRepository extends JpaRepository<Handover, UUID> {

  /** The bags that this person has taken in since then, the last one first. */
  @Query("""
      select h from Handover h join fetch h.order where h.shopPerson.id = ?1 and h.direction = com.ironman.model.HandoverDirection.into_shop
      and h.struckAt is null and h.handedAt > ?2 order by h.handedAt desc""")
  List<Handover> findTakenIn(UUID person, Instant since);

  /** Every time these parcels left the shop, the last time last. */
  @Query("""
      select h from Handover h where h.order.id in ?1 and h.direction = com.ironman.model.HandoverDirection.out_of_shop
      and h.struckAt is null order by h.handedAt""")
  List<Handover> findOut(Collection<UUID> orders);
}
