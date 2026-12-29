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
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Where a delivery man was at one moment of his working day. */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "way_points")
public class WayPoint {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "delivery_man_id", updatable = false)
  private User deliveryMan;

  @Column(nullable = false, updatable = false)
  private BigDecimal latitude;

  @Column(nullable = false, updatable = false)
  private BigDecimal longitude;

  @Column(updatable = false)
  private BigDecimal accuracy;

  @Column(name = "found_at", nullable = false, updatable = false)
  private Instant foundAt;

  public WayPoint(User deliveryMan, BigDecimal latitude, BigDecimal longitude, BigDecimal accuracy, Instant foundAt) {
    this.deliveryMan = deliveryMan;
    this.latitude = latitude;
    this.longitude = longitude;
    this.accuracy = accuracy;
    this.foundAt = foundAt;
  }
}
