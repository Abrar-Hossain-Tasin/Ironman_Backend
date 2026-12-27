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
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A notice, a promotion or a sale. English may be missing, then the Bangla text is shown. Without any title there is only the picture. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "announcements")
public class Announcement {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private AnnouncementKind kind;

  private String title;

  @Column(name = "title_bn")
  private String titleBn;

  private String text;

  @Column(name = "text_bn")
  private String textBn;

  @Column(name = "picture_id")
  private UUID pictureId;

  /** The picture is a design of the shop with words in it. It is the announcement. */
  @Column(name = "whole_picture", nullable = false)
  private boolean wholePicture;

  @Column(name = "coupon_id")
  private UUID couponId;

  /** By itself, as soon as somebody comes in. False: only a line at the top. */
  @Column(nullable = false)
  private boolean opens = true;

  /** Its picture stands on the landing page too, as long as it runs. */
  @Column(name = "on_page", nullable = false)
  private boolean onPage;

  @Column(name = "first_day", nullable = false)
  private LocalDate firstDay;

  /** This day too. Empty: until somebody switches it off. */
  @Column(name = "last_day")
  private LocalDate lastDay;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "changed_by")
  private User changedBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  public boolean isOver(LocalDate today) {
    return lastDay != null && lastDay.isBefore(today);
  }
}
