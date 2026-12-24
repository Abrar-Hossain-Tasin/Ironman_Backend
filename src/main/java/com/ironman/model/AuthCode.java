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

/** A code that was sent by SMS or e-mail. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "auth_codes")
public class AuthCode {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private AuthCodePurpose purpose;

  /** The phone number or e-mail address. */
  @Column(name = "sent_to", nullable = false)
  private String sentTo;

  /** Empty, if there is no account yet. */
  @Column(name = "user_id")
  private UUID userId;

  @Column(name = "code_hash", nullable = false)
  private String codeHash;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "consumed_at")
  private Instant consumedAt;

  @Column(nullable = false)
  private int attempts = 0;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt = Instant.now();
}
