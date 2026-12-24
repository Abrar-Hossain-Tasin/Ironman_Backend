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

/** Money back to a customer. Written down when it is paid, with a bKash number or a signature. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "refunds")
public class Refund {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id", updatable = false)
  private LaundryOrder order;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private RefundKind kind = RefundKind.bill;

  @Column(name = "issue_id", updatable = false)
  private UUID issueId;

  @Column(nullable = false, updatable = false)
  private BigDecimal amount;

  @Column(nullable = false, updatable = false)
  private String reason;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PaidWith method;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private RefundStatus status = RefundStatus.pending;

  /** The number of bKash. */
  @Column(name = "transaction_reference")
  private String transactionReference;

  /** Who signed for cash. */
  @Column(name = "signed_by_name")
  private String signedByName;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "requested_by", updatable = false)
  private User requestedBy;

  @Column(name = "requested_at", nullable = false, updatable = false)
  private Instant requestedAt = Instant.now();

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "processed_by")
  private User processedBy;

  @Column(name = "processed_at")
  private Instant processedAt;

  /** The day it was paid. */
  @Column(name = "business_day")
  private LocalDate businessDay;

  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;

  @Column(name = "struck_reason")
  private String struckReason;

  @Column(name = "struck_day")
  private LocalDate struckDay;

  /** @param proof the number of bKash, or who signed for the cash */
  public void isPaid(PaidWith how, String proof, User who) {
    method = how;
    transactionReference = how == PaidWith.bkash ? proof : null;
    signedByName = how == PaidWith.cash ? proof : null;
    status = RefundStatus.processed;
    processedBy = who;
    processedAt = Instant.now();
    businessDay = ShopTime.today();
  }

  /** It was typed wrong. */
  public void strikeOut(User who, String why) {
    status = RefundStatus.failed;
    struckAt = Instant.now();
    struckBy = who;
    struckReason = why;
    struckDay = ShopTime.today();
  }
}
