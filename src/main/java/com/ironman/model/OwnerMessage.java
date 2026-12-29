package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** An owner has said whether this kind of message shall come. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "owner_messages")
@IdClass(OwnerMessage.Key.class)
public class OwnerMessage {
  @Id
  @Column(name = "user_id")
  private UUID userId;

  @Id
  @Enumerated(EnumType.STRING)
  private MessageKind kind;

  @Column(nullable = false)
  private boolean wanted;

  @Column(name = "changed_at", nullable = false)
  private Instant changedAt;

  public OwnerMessage(UUID userId, MessageKind kind, boolean wanted) {
    this.userId = userId;
    this.kind = kind;
    this.wanted = wanted;
    this.changedAt = Instant.now();
  }

  public record Key(UUID userId, MessageKind kind) implements Serializable {}
}
