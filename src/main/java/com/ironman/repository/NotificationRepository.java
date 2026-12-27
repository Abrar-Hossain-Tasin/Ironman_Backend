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
  /** Who has got exactly this about the order since then. */
  @Query("select n.user.id from Notification n where n.referenceId = ?1 and n.title = ?2 and n.body = ?3 and n.createdAt >= ?4")
  Set<UUID> findWhoGot(UUID order, String title, String body, Instant since);

  List<Notification> findByUserIdOrderByCreatedAtDesc(UUID userId);

  boolean existsByReferenceIdAndUserIdAndKindAndCreatedAtGreaterThanEqual(UUID order, UUID user, MessageKind kind, Instant since);

  /** Orders about which this was told since then. */
  @Query("select n.referenceId from Notification n where n.type = ?1 and n.createdAt >= ?2")
  Set<UUID> findOrdersTold(String type, Instant since);
}
