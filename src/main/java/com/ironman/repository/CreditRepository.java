package com.ironman.repository;

import com.ironman.model.Credit;
import com.ironman.model.UserRole;
import java.math.BigDecimal;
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

  /** Several small ones for the same order count together, or the limit would mean nothing. */
  @Query("select coalesce(sum(c.amount), 0) from Credit c where c.fromOrder.id = ?1 and c.struckAt is null and c.givenBy.role = ?2")
  BigDecimal sumGivenFor(UUID order, UserRole by);
}
