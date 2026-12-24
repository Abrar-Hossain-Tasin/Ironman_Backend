package com.ironman.repository;

import com.ironman.model.AuthCode;
import com.ironman.model.AuthCodePurpose;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AuthCodeRepository extends JpaRepository<AuthCode, UUID> {
  /** Locks the row, so that many tries at the same moment are counted one after the other. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<AuthCode> findTopBySentToAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
      String sentTo, AuthCodePurpose purpose);

  List<AuthCode> findBySentToAndPurposeAndConsumedAtIsNull(String sentTo, AuthCodePurpose purpose);

  List<AuthCode> findBySentToAndCreatedAtAfterOrderByCreatedAtDesc(String sentTo, Instant after);

  /** How many codes went out by SMS since then, to everybody together. */
  long countBySentToStartingWithAndCreatedAtAfter(String firstSign, Instant after);

  /** New codes wait here for each other until the end of the transaction, so that no limit is passed by two at once. */
  @Query(value = "select 1 from pg_advisory_xact_lock(hashtext('auth_codes'))", nativeQuery = true)
  Integer oneAfterTheOther();

  long deleteByCreatedAtBefore(Instant cutoff);
}
