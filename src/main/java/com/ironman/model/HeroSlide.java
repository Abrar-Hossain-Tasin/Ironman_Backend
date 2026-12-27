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

/** What the top of the landing page says. English may be missing, then the Bangla text is shown. Without any title there is only the picture. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "hero_slides")
public class HeroSlide {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  private String title;

  @Column(name = "title_bn")
  private String titleBn;

  /** The last words of the title, in red. */
  @Column(name = "title_end")
  private String titleEnd;

  @Column(name = "title_end_bn")
  private String titleEndBn;

  private String text;

  @Column(name = "text_bn")
  private String textBn;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private HeroDrawing drawing = HeroDrawing.iron;

  /** Only the id, so that the picture itself is not loaded with every slide. */
  @Column(name = "picture_id")
  private UUID pictureId;

  /** The picture is a design of the shop with words in it. Nothing of it is cut off. */
  @Column(name = "whole_picture", nullable = false)
  private boolean wholePicture;

  @Column(name = "display_order", nullable = false)
  private int displayOrder;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "changed_by")
  private User changedBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();
}
