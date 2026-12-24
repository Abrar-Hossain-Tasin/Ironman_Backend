package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Who changed what, and why. The database lets nobody change or delete an entry. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "change_log")
public class ChangeLogEntry {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "changed_at", nullable = false)
  private Instant changedAt = Instant.now();

  /** Empty, if the system did it by itself. */
  @Column(name = "changed_by")
  private UUID changedBy;

  @Enumerated(EnumType.STRING)
  @Column(name = "actor_role")
  private UserRole actorRole;

  @Column(nullable = false)
  private String subject;

  @Column(name = "subject_id", nullable = false)
  private String subjectId;

  /** Filled, if the change belongs to an order. */
  @Column(name = "order_id")
  private UUID orderId;

  @Column(nullable = false)
  private String what;

  @Column(name = "old_value")
  private String oldValue;

  @Column(name = "new_value")
  private String newValue;

  @Column(nullable = false)
  private String reason;
}
