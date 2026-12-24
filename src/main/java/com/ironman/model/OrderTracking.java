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
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** An order, or one of its parts, got a new status. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "order_tracking")
public class OrderTracking {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id")
  private LaundryOrder order;

  /** Empty: the whole order. */
  @Enumerated(EnumType.STRING)
  private PartKind part;

  @Column(nullable = false)
  private String status;

  private String description;

  /** Empty: the system. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "updated_by")
  private User updatedBy;

  @Enumerated(EnumType.STRING)
  @Column(name = "actor_role")
  private UserRole actorRole;

  @Column(name = "location_lat")
  private BigDecimal locationLat;

  @Column(name = "location_lng")
  private BigDecimal locationLng;

  /** When it happened. A phone without internet tells it later. */
  @Column(nullable = false)
  private Instant timestamp = Instant.now();

  @Column(name = "saved_at", nullable = false)
  private Instant savedAt = Instant.now();
}
