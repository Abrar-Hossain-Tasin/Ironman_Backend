package com.ironman.model;

import com.ironman.config.ShopTime;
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
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Taken off the next order. Never paid out, and good for one order only. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "credits")
public class Credit {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "customer_id", updatable = false)
  private User customer;

  @Column(nullable = false, updatable = false)
  private BigDecimal amount;

  @Column(nullable = false, updatable = false)
  private String reason;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "given_by", updatable = false)
  private User givenBy;

  @Column(name = "given_at", nullable = false, updatable = false)
  private Instant givenAt = Instant.now();

  @Column(name = "expires_on", nullable = false, updatable = false)
  private LocalDate expiresOn;

  /** What it was given for. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "from_order_id", updatable = false)
  private LaundryOrder fromOrder;

  /** Empty again if that order is cancelled before the pickup. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "used_on_order_id")
  private LaundryOrder usedOn;

  @Column(name = "used_amount")
  private BigDecimal usedAmount;

  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;

  @Column(name = "struck_reason")
  private String struckReason;

  /** Two bookings at the same moment cannot use it twice. */
  @Version
  private int version;

  public boolean isUsable() {
    return usedOn == null && struckAt == null && !expiresOn.isBefore(ShopTime.today());
  }

  public void use(LaundryOrder order, BigDecimal used) {
    usedOn = order;
    usedAmount = used;
  }

  public void giveBack() {
    usedOn = null;
    usedAmount = null;
  }

  public void strikeOut(User who, String why) {
    struckAt = Instant.now();
    struckBy = who;
    struckReason = why;
  }
}
