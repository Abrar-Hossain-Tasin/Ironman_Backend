package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** A logo that everybody may see. It never changes: a new one is a new row. */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "shop_logos")
public class ShopLogo {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(nullable = false)
  private byte[] png;

  @Column(nullable = false)
  private int width;

  @Column(nullable = false)
  private int height;

  /** One can see through its background, so it can be shown in white on a dark one. */
  @Column(name = "is_clear", nullable = false)
  private boolean clear;

  @Column(name = "added_by", nullable = false)
  private UUID addedBy;

  @Column(name = "added_at", nullable = false)
  private Instant addedAt = Instant.now();

  public ShopLogo(byte[] png, int width, int height, boolean clear, UUID addedBy) {
    this.png = png;
    this.width = width;
    this.height = height;
    this.clear = clear;
    this.addedBy = addedBy;
  }
}
