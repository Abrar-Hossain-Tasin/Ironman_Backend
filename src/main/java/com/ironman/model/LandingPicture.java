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

/** A picture that everybody may see. It never changes. The photos of the clothes are {@link Photo}. */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "landing_pictures")
public class LandingPicture {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(nullable = false)
  private byte[] jpeg;

  /** In points. Empty: older than these two. */
  private Integer width;

  private Integer height;

  @Column(name = "added_by", nullable = false)
  private UUID addedBy;

  @Column(name = "added_at", nullable = false)
  private Instant addedAt = Instant.now();

  public LandingPicture(byte[] jpeg, int width, int height, UUID addedBy) {
    this.jpeg = jpeg;
    this.width = width;
    this.height = height;
    this.addedBy = addedBy;
  }
}
