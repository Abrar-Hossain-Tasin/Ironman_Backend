package com.ironman.repository;

import com.ironman.model.AuthCode;
import com.ironman.model.AuthCodePurpose;
import com.ironman.model.User;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface AuthCodeRepository extends JpaRepository<AuthCode, UUID> {

  /** Locks the row, so that many tries at the same moment are counted one after the other. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<AuthCode> findTopByUserAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
      User user, AuthCodePurpose purpose);

  List<AuthCode> findByUserAndPurposeAndConsumedAtIsNull(User user, AuthCodePurpose purpose);

  long deleteByExpiresAtBefore(Instant cutoff);
}
