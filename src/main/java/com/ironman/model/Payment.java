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
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Money from a customer. The amount never changes: a wrong entry is struck out with name and reason, and the right
 * one is added.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "payments")
public class Payment {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id", updatable = false)
  private LaundryOrder order;

  /** Empty: paid earlier, or in the shop. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "stop_id", updatable = false)
  private Stop stop;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private PaidWith method;

  @Column(nullable = false, updatable = false)
  private BigDecimal amount;

  /** Who handed over the money. */
  @Column(name = "paid_by_name", nullable = false)
  private String paidByName;

  /** Who took the cash, or typed the bKash number. */
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "collected_by", updatable = false)
  private User collectedBy;

  /** The delivery man who carries it. Empty: it went straight into the shop. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "cash_holder_id", updatable = false)
  private User cashHolder;

  /** The transaction number of bKash. It counts once. */
  @Column(name = "payment_reference", updatable = false)
  private String paymentReference;

  @Column(name = "payer_phone")
  private String payerPhone;

  /** Empty: nobody has looked it up yet. */
  @Column(name = "bkash_found")
  private Boolean bkashFound;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "verified_by")
  private User verifiedBy;

  @Column(name = "verified_at")
  private Instant verifiedAt;

  @Column(name = "collected_at", nullable = false, updatable = false)
  private Instant collectedAt = Instant.now();

  /** The day whose money it is. */
  @Column(name = "business_day", nullable = false, updatable = false)
  private LocalDate businessDay = ShopTime.today();

  @Column(name = "saved_at", nullable = false, updatable = false)
  private Instant savedAt = Instant.now();

  @Column(updatable = false)
  private String notes;

  /** Cash that came with a step that did not fit: why the office must look at it. */
  @Column(name = "to_check", updatable = false)
  private String toCheck;

  /** The envelope it went into. Empty: the delivery man still has it, or it never was cash at the door. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "envelope_id")
  private CashEnvelope envelope;

  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;

  @Column(name = "struck_reason")
  private String struckReason;

  @Column(name = "struck_day")
  private LocalDate struckDay;

  public void lookedUp(boolean found, User who) {
    bkashFound = found;
    verifiedBy = who;
    verifiedAt = Instant.now();
  }

  /** Somebody has asked, and the marked cash is right. */
  public void confirmCash(User who) {
    verifiedBy = who;
    verifiedAt = Instant.now();
  }

  /** @param day the one whose money changes. Its books have to be open */
  public void strikeOut(User who, String reason, LocalDate day) {
    struckAt = Instant.now();
    struckBy = who;
    struckReason = reason;
    struckDay = day;
  }
}
