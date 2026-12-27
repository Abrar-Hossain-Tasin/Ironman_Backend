package com.ironman.repository;

import com.ironman.model.PaidWith;
import com.ironman.model.Payment;
import java.time.Instant;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

  /** Everything is in here, also what was struck out. */
  List<Payment> findByOrderIdOrderByCollectedAtDesc(UUID orderId);

  @Query("select p.order.id from Payment p where p.id = ?1")
  Optional<UUID> findOrderOf(UUID payment);

  /** The same number for a second order is refused, also if it is the number of a refund: the rule bkash_number_once. */
  @NativeQuery("""
      select exists (select 1 from payments where upper(payment_reference) = upper(?1) and bkash_found is not false and struck_at is null)
        or exists (select 1 from refunds where upper(transaction_reference) = upper(?1) and status = 'processed')""")
  boolean isKnown(String transactionId);

  /** bKash numbers that nobody has looked up yet, and cash that a phone reported for a step that did not fit. The oldest first. */
  @EntityGraph(attributePaths = {"order", "order.customer", "collectedBy"})
  @Query("""
      select p from Payment p where p.verifiedAt is null and p.struckAt is null
      and (p.method = com.ironman.model.PaidWith.bkash or p.toCheck is not null) order by p.collectedAt""")
  List<Payment> findToCheck();

  /** These numbers were not in the list of bKash before. The newest first. */
  @EntityGraph(attributePaths = {"order", "verifiedBy"})
  @Query("select p from Payment p where p.bkashFound = false and p.paymentReference in ?1 order by p.verifiedAt desc")
  List<Payment> findRefused(Collection<String> transactionIds);

  @EntityGraph(attributePaths = {"order", "order.customer", "collectedBy", "verifiedBy"})
  @Query("select p from Payment p where p.businessDay between ?1 and ?2 order by p.collectedAt desc")
  List<Payment> findBetween(LocalDate from, LocalDate to);

  // ── Cash of the delivery men ─────────────────────────────────────────────────

  /** What a delivery man still carries, the newest first. */
  @EntityGraph(attributePaths = "order")
  @Query("select p from Payment p where p.cashHolder.id = ?1 and p.envelope is null and p.struckAt is null order by p.collectedAt desc")
  List<Payment> findWithoutEnvelope(UUID holder);

  /** Taken off by the office before it went into an envelope. */
  @EntityGraph(attributePaths = "order")
  List<Payment> findByCashHolderIdAndEnvelopeIsNullAndStruckAtAfterOrderByStruckAtDesc(UUID holder, Instant since);

  @Query("select coalesce(sum(p.amount), 0) from Payment p where p.stop.id = ?1 and p.method = com.ironman.model.PaidWith.cash and p.struckAt is null")
  BigDecimal sumCashOf(UUID stop);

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

  /** Like the view day_money: what is struck out goes off on the day of the correction, because a closed day stays as it is. */
  @Query("""
      select p.method as method, p.bkashFound as found, sum(case when p.businessDay = ?1 then p.amount else 0 end)
        - sum(case when p.struckDay = ?1 then p.amount else 0 end) as total from Payment p
      where (p.businessDay = ?1 or p.struckDay = ?1) and (p.bkashFound is null or p.bkashFound = true) group by p.method, p.bkashFound""")
  List<TakenIn> sumsOf(LocalDate day);

  // ── Sums for the report ──────────────────────────────────────────────────────

  interface MoneyOfADay {
    LocalDate getDay();

    BigDecimal getTotal();
  }

  /** Cash, and bKash that was found. A number that nobody has looked up is not income yet. What is struck out goes off on the day of the correction. */
  @NativeQuery("""
      select m.day, sum(m.amount) as total from (
        select business_day as day, amount from payments where method = 'cash' or bkash_found
        union all
        select struck_day, -amount from payments where struck_at is not null and (method = 'cash' or bkash_found)) m
      where m.day >= ?1 group by m.day""")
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
