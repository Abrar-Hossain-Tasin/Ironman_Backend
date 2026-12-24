package com.ironman.repository;

import com.ironman.model.PaidWith;
import com.ironman.model.Payment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

  /** Everything is in here, also what was struck out. */
  List<Payment> findByOrderIdOrderByCollectedAtDesc(UUID orderId);

  @Query("select p.order.id from Payment p where p.id = ?1")
  Optional<UUID> findOrderOf(UUID payment);

  /** The same number for a second order is refused: the rule bkash_number_once. */
  @Query("""
      select count(p) > 0 from Payment p where upper(p.paymentReference) = upper(?1)
      and (p.bkashFound is null or p.bkashFound = true) and p.struckAt is null""")
  boolean isKnown(String transactionId);

  /** bKash numbers that nobody has looked up yet, and cash that a phone reported for a step that did not fit. The oldest first. */
  @EntityGraph(attributePaths = {"order", "order.customer", "collectedBy"})
  @Query("""
      select p from Payment p where p.verifiedAt is null and p.struckAt is null
      and (p.method = com.ironman.model.PaidWith.bkash or p.toCheck is not null) order by p.collectedAt""")
  List<Payment> findToCheck();

  @EntityGraph(attributePaths = {"order", "order.customer", "collectedBy", "verifiedBy"})
  @Query("select p from Payment p where p.businessDay between ?1 and ?2 order by p.collectedAt desc")
  List<Payment> findBetween(LocalDate from, LocalDate to);

  // ── Cash of the delivery men ─────────────────────────────────────────────────

  /** What a delivery man still carries, the newest first. */
  @EntityGraph(attributePaths = "order")
  @Query("select p from Payment p where p.cashHolder.id = ?1 and p.envelope is null and p.struckAt is null order by p.collectedAt desc")
  List<Payment> findWithoutEnvelope(UUID holder);

  @Query("select coalesce(sum(p.amount), 0) from Payment p where p.cashHolder.id = ?1 and p.envelope is null and p.struckAt is null")
  BigDecimal sumWithoutEnvelope(UUID holder);

  @EntityGraph(attributePaths = {"order", "order.customer", "collectedBy", "verifiedBy"})
  List<Payment> findByEnvelopeIdOrderByCollectedAt(UUID envelope);

  interface TakenIn {
    PaidWith getMethod();

    /** Only for bKash. Empty: nobody has looked it up. */
    Boolean getFound();

    BigDecimal getTotal();
  }

  @Query("""
      select p.method as method, p.bkashFound as found, sum(p.amount) as total from Payment p
      where p.businessDay = ?1 and p.struckAt is null and (p.bkashFound is null or p.bkashFound = true) group by p.method, p.bkashFound""")
  List<TakenIn> sumsOf(LocalDate day);

  // ── Sums for the report ──────────────────────────────────────────────────────

  interface MoneyOfADay {
    LocalDate getDay();

    BigDecimal getTotal();
  }

  /** Cash, and bKash that was found. A number that nobody has looked up is not income yet. */
  @Query("""
      select p.businessDay as day, sum(p.amount) as total from Payment p where p.businessDay >= ?1 and p.struckAt is null
      and (p.method = com.ironman.model.PaidWith.cash or p.bkashFound = true) group by p.businessDay""")
  List<MoneyOfADay> sumByDaySince(LocalDate from);

  @Query("""
      select coalesce(sum(p.amount), 0) from Payment p where p.method = com.ironman.model.PaidWith.bkash
      and p.bkashFound is null and p.struckAt is null""")
  BigDecimal sumToCheck();

  interface CashOfAPerson {
    String getName();

    BigDecimal getTotal();

    long getCount();
  }

  @Query("""
      select p.collectedBy.fullName as name, sum(p.amount) as total, count(p) as count from Payment p
      where p.businessDay >= ?1 and p.method = com.ironman.model.PaidWith.cash and p.struckAt is null
      group by p.collectedBy.id, p.collectedBy.fullName order by sum(p.amount) desc""")
  List<CashOfAPerson> sumCashByPersonSince(LocalDate from, Limit limit);
}
