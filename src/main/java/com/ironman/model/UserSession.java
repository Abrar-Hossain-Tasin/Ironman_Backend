package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

/** One sign-in on one phone or browser. When the row is ended, the sign-in is ended. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_sessions")
public class UserSession {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id")
  private User user;

  /** Only the hash of the long token is kept. The token changes with every use. */
  @Column(name = "token_hash", nullable = false)
  private String tokenHash;

  @Column(name = "old_token_hash")
  private String oldTokenHash;

  /** When the token changed last. */
  @Column(name = "token_since", nullable = false)
  private Instant tokenSince = Instant.now();

  @Column(nullable = false)
  private String client = "website";

  /** Which app is on the phone. Empty for the website. */
  @Column(name = "app_version")
  private String appVersion;

  /** Where messages for this phone go to. */
  @Column(name = "push_token")
  private String pushToken;

  /** For people, for example "Chrome, Android". */
  private String device;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt = Instant.now();

  @Column(name = "last_used_at", nullable = false)
  private Instant lastUsedAt = Instant.now();

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "ended_at")
  private Instant endedAt;

  /** signed_out, password_changed, switched_off or replaced. */
  @Column(name = "end_reason")
  private String endReason;

  public boolean isApp() {
    return client.equals("app");
  }

  public boolean isOpen() {
    return endedAt == null && expiresAt.isAfter(Instant.now());
  }
}
