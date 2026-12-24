package com.ironman.repository;

import com.ironman.model.MoneyTransfer;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MoneyTransferRepository extends JpaRepository<MoneyTransfer, UUID> {

  @EntityGraph(attributePaths = {"person", "madeBy"})
  List<MoneyTransfer> findByBusinessDayBetweenOrderByMadeAtDesc(LocalDate from, LocalDate until);

  /** What a delivery man got after the last envelope. */
  @EntityGraph(attributePaths = {"person", "madeBy"})
  List<MoneyTransfer> findByPersonIdAndMadeAtAfterOrderByMadeAtDesc(UUID person, Instant after);

  /** The change that a delivery man got after the last envelope. */
  @Query("""
      select coalesce(sum(t.amount), 0) from MoneyTransfer t where t.person.id = ?1 and t.madeAt > ?2
      and t.fromPlace = com.ironman.model.MoneyPlace.shop_cash""")
  BigDecimal sumOfChange(UUID person, Instant after);
}
