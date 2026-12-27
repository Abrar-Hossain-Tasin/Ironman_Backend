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

/** The money of one delivery man after a shift. The accounts admin counts it, and a difference needs an explanation. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "cash_envelopes")
public class CashEnvelope {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "delivery_man_id", updatable = false)
  private User deliveryMan;

  @Column(name = "business_day", nullable = false, updatable = false)
  private LocalDate businessDay = ShopTime.today();

  /** What stood on the name at that moment, with the change. The database checks it. */
  @Column(name = "expected_amount", nullable = false, updatable = false)
  private BigDecimal expectedAmount;

  /** The part of it that was open from earlier envelopes. */
  @Column(name = "carried_amount", nullable = false, updatable = false)
  private BigDecimal carriedAmount;

  /** What the delivery man wrote on it. */
  @Column(nullable = false, updatable = false)
  private BigDecimal amount;

  @Enumerated(EnumType.STRING)
  @Column(name = "handed_to", nullable = false, updatable = false)
  private HandedTo handedTo;

  @Column(updatable = false)
  private String note;

  @Column(name = "closed_at", nullable = false, updatable = false)
  private Instant closedAt = Instant.now();

  @Column(name = "counted_amount")
  private BigDecimal countedAmount;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "counted_by")
  private User countedBy;

  @Column(name = "counted_at")
  private Instant countedAt;

  /** What was typed first, if that was wrong. */
  @Column(name = "first_counted")
  private BigDecimal firstCounted;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "recounted_by")
  private User recountedBy;

  @Column(name = "recounted_at")
  private Instant recountedAt;

  @Column(name = "recounted_reason")
  private String recountedReason;

  private String explanation;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "explained_by")
  private User explainedBy;

  @Column(name = "explained_at")
  private Instant explainedAt;

  /** What the delivery man says about the difference. */
  private String answer;

  @Column(name = "answered_at")
  private Instant answeredAt;

  public void count(BigDecimal found, User who) {
    countedAmount = found;
    countedBy = who;
    countedAt = Instant.now();
  }

  /** The first number stays, and the database allows it only once. */
  public void countAgain(BigDecimal found, String reason, User who) {
    firstCounted = countedAmount;
    countedAmount = found;
    recountedBy = who;
    recountedAt = Instant.now();
    recountedReason = reason;
  }

  public void explain(String text, User who) {
    explanation = text;
    explainedBy = who;
    explainedAt = Instant.now();
  }

  public void answer(String text) {
    answer = text;
    answeredAt = Instant.now();
  }
}
