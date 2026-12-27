package com.ironman.repository;

import com.ironman.model.Credit;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CreditRepository extends JpaRepository<Credit, UUID> {

  /** What the customer can use today. What ends first is used first. */
  @Query("""
      select c from Credit c where c.customer.id = ?1 and c.usedOn is null and c.struckAt is null and c.expiresOn >= ?2
      order by c.expiresOn, c.givenAt""")
  List<Credit> findUsable(UUID customer, LocalDate today);

  @EntityGraph(attributePaths = {"customer", "givenBy", "fromOrder", "usedOn", "struckBy"})
  List<Credit> findByFromOrderIdOrderByGivenAtDesc(UUID order);

  @EntityGraph(attributePaths = {"customer", "givenBy", "fromOrder", "usedOn", "struckBy"})
  List<Credit> findByGivenAtGreaterThanEqualOrderByGivenAtDesc(Instant from);
}
