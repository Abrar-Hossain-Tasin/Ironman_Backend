package com.ironman.repository;

import com.ironman.model.UserSession;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {
  @Query("select s from UserSession s join fetch s.user where s.id = :id")
  Optional<UserSession> findWithUser(@Param("id") UUID id);

  /** Locks the row, so that two requests with the same token go one after the other. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select s from UserSession s where s.tokenHash = :hash or s.oldTokenHash = :hash")
  Optional<UserSession> findByToken(@Param("hash") String hash);

  @Query("select s from UserSession s where s.user.id = :user and s.endedAt is null and s.expiresAt > :now "
      + "order by s.lastUsedAt desc")
  List<UserSession> findOpen(@Param("user") UUID user, @Param("now") Instant now);

  /** Also those that have ended. They are kept for a month. */
  List<UserSession> findTop20ByUserIdOrderByLastUsedAtDesc(UUID user);

  @Modifying
  @Query("update UserSession s set s.lastUsedAt = :now where s.id = :id and s.lastUsedAt < :now")
  void heardFrom(@Param("id") UUID id, @Param("now") Instant now);

  @Modifying(flushAutomatically = true)
  @Query("update UserSession s set s.pushToken = null where s.pushToken = :token")
  int forgetPushToken(@Param("token") String token);

  /** Also those that have ended: the office wants to know when somebody was last heard from. The newest first. */
  @Query("select s from UserSession s where s.client = 'app' and s.user.id in :people order by s.lastUsedAt desc")
  List<UserSession> findInTheApp(@Param("people") Collection<UUID> people);

  /** The phones that a message to this person goes to. */
  @Query("select s.pushToken from UserSession s where s.user.id = :user and s.endedAt is null and s.expiresAt > :now "
      + "and s.pushToken is not null")
  List<String> findPushTokens(@Param("user") UUID user, @Param("now") Instant now);

  /** Ends the open sign-ins of a person, all but one. */
  @Modifying(flushAutomatically = true)
  @Query("update UserSession s set s.endedAt = :now, s.endReason = :reason "
      + "where s.user.id = :user and s.endedAt is null and s.id <> :except")
  int endAll(@Param("user") UUID user, @Param("reason") String reason, @Param("except") UUID except, @Param("now") Instant now);

  @Modifying
  @Query("delete from UserSession s where s.expiresAt < :before or s.endedAt < :before")
  int deleteOld(@Param("before") Instant before);
}
