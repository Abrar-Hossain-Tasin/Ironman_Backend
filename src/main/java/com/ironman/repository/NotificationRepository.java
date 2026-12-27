package com.ironman.repository;

import com.ironman.model.MessageKind;
import com.ironman.model.Notification;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {
  List<Notification> findByUserIdOrderByCreatedAtDesc(UUID userId);

  boolean existsByReferenceIdAndUserIdAndKindAndCreatedAtGreaterThanEqual(UUID order, UUID user, MessageKind kind, Instant since);

  /** Orders about which this was told since then. */
  @Query("select n.referenceId from Notification n where n.type = ?1 and n.createdAt >= ?2")
  Set<UUID> findOrdersTold(String type, Instant since);
}
