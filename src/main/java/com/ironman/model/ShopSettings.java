package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** The shop's numbers. A change is a new version, and an order keeps the version it was booked with. */
@Getter
@NoArgsConstructor
@Entity
@Immutable
@Table(name = "shop_settings")
public class ShopSettings {
  @Id
  private Integer version;

  @Column(name = "delivery_charge", nullable = false)
  private BigDecimal deliveryCharge;

  @Column(name = "free_delivery_from", nullable = false)
  private BigDecimal freeDeliveryFrom;

  /** For the third trip and every later one. */
  @Column(name = "extra_trip_charge", nullable = false)
  private BigDecimal extraTripCharge;

  /** So long a customer can report a problem. After that the order is closed. */
  @Column(name = "claim_hours", nullable = false)
  private int claimHours;

  @Column(name = "default_piece_limit", nullable = false)
  private int defaultPieceLimit;

  /** 0 is Sunday. Empty: open every day. */
  @Column(name = "weekly_day_off")
  private Integer weeklyDayOff;

  @Column(name = "bkash_number")
  private String bkashNumber;

  @Column(name = "shop_phone")
  private String shopPhone;
}
