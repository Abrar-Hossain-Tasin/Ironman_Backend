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
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** How the office has written a text from a moment on. The newest one of a key counts. */
@Getter
@NoArgsConstructor
@Entity
@Immutable
@Table(name = "shop_texts")
public class ShopText {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false)
  private String key;

  /** Empty in both languages: as the system brings it. */
  private String english;

  private String bangla;

  @Column(name = "is_shown", nullable = false)
  private boolean shown = true;

  @Column(name = "changed_at", nullable = false)
  private Instant changedAt = Instant.now();

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "changed_by")
  private User changedBy;

  @Column(nullable = false)
  private String reason;

  public ShopText(String key, String english, String bangla, boolean shown, User changedBy, String reason) {
    this.key = key;
    this.english = english;
    this.bangla = bangla;
    this.shown = shown;
    this.changedBy = changedBy;
    this.reason = reason;
  }

  /** The office has gone back to what the system brings. */
  public boolean isStandard() {
    return english == null && bangla == null && shown;
  }
}
