package com.ironman.repository;

import com.ironman.model.CashEnvelope;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;

public interface CashEnvelopeRepository extends JpaRepository<CashEnvelope, UUID> {

  @EntityGraph(attributePaths = {"countedBy", "explainedBy", "recountedBy"})
  List<CashEnvelope> findTop14ByDeliveryManIdOrderByClosedAtDesc(UUID man);

  Optional<CashEnvelope> findFirstByDeliveryManIdOrderByClosedAtDesc(UUID man);

  /** The envelope of the evening on which this money was taken, if it is closed already. */
  Optional<CashEnvelope> findFirstByDeliveryManIdAndClosedAtGreaterThanEqualOrderByClosedAt(UUID man, Instant taken);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select e from CashEnvelope e where e.id = ?1")
  Optional<CashEnvelope> findForUpdate(UUID id);

  boolean existsByDeliveryManIdAndCountedAtIsNull(UUID man);

  @EntityGraph(attributePaths = {"deliveryMan", "countedBy", "explainedBy", "recountedBy"})
  List<CashEnvelope> findByBusinessDayInOrderByClosedAt(Collection<LocalDate> days);

  interface Result {
    UUID getId();

    /** With the payments that a phone reported later, and without those that were struck out. */
    BigDecimal getExpected();

    BigDecimal getDifference();

    boolean getRed();
  }

  @NativeQuery("select id, expected, difference, is_red as red from envelope_results where id in ?1")
  List<Result> results(Collection<UUID> envelopes);
}
