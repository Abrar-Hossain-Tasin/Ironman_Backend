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

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "service_categories")
public class ServiceCategory {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  /** wash, dry_clean, iron, wash_iron, steam, or made of the English name of a service that the office has added. */
  @Column(nullable = false, unique = true)
  private String code;

  @Column(nullable = false, unique = true)
  private String name;

  @Column(name = "name_bn", nullable = false, unique = true)
  private String nameBn;

  private String description;

  @Column(name = "description_bn")
  private String descriptionBn;

  /** The steps in the shop follow from the next three. */
  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PartKind part;

  @Column(name = "needs_cleaning", nullable = false)
  private boolean needsCleaning;

  @Column(name = "needs_ironing", nullable = false)
  private boolean needsIroning;

  /** So many days after the pickup the clothes come back. */
  @Column(name = "service_days", nullable = false)
  private int serviceDays;

  /** So many hours after the pickup it can come back on the same day, for a higher price. Empty: never on the same day. */
  @Column(name = "same_day_hours")
  private Integer sameDayHours;

  /** The drawing beside it on the pages. */
  @Column(nullable = false)
  private String icon = "steam";

  @Column(name = "icon_url")
  private String iconUrl;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @Column(name = "display_order", nullable = false)
  private int displayOrder;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();
}
