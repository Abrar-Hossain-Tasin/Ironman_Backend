package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "notifications")
public class Notification {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id")
  private User user;

  @Column(nullable = false)
  private String title;

  @Column(nullable = false)
  private String body;

  /** Nothing: somebody has typed it, or it is from before V21. Then there is only the one text. */
  @Column(name = "title_bn")
  private String titleBn;

  @Column(name = "body_bn")
  private String bodyBn;

  @Column(nullable = false)
  private String type;

  /** What it is about. A tap opens the page that fits. Nothing: from before V23. */
  @Enumerated(EnumType.STRING)
  private MessageKind kind;

  @Column(name = "reference_id")
  private UUID referenceId;

  /** The single piece of this order that it is about. Nothing: the whole order. */
  @Column(name = "piece_id")
  private UUID pieceId;

  @Column(name = "is_read", nullable = false)
  private boolean read;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt = Instant.now();
}
