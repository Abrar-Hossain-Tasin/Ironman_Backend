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

/** Bags or a parcel changed hands between the shop and a delivery man. Both names are saved. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "handovers")
public class Handover {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id")
  private LaundryOrder order;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "stop_id")
  private Stop stop;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private HandoverDirection direction;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "delivery_man_id")
  private User deliveryMan;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "shop_person_id")
  private User shopPerson;

  @Column(name = "bag_count", nullable = false)
  private int bagCount;

  /** What the delivery man has to take for the parcel. */
  @Column(name = "amount_due")
  private BigDecimal amountDue;

  @Column(name = "handed_at", nullable = false)
  private Instant handedAt = Instant.now();

  @Column(name = "saved_at", nullable = false, updatable = false)
  private Instant savedAt = Instant.now();

  /** The wrong bag was taken in. The row stays, and does not count. */
  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;

  @Column(name = "struck_reason")
  private String struckReason;

  public void strike(User who, String why) {
    this.struckAt = Instant.now();
    this.struckBy = who;
    this.struckReason = why;
  }
}
