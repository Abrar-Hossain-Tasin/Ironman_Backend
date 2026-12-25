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

/** The owner thinks about a cut from somebody's pay, for one piece or one envelope. The person sees the record and answers first. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "pay_cuts")
public class PayCut {
  public enum Decision { no_cut, cut }

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "worker_id", updatable = false)
  private User worker;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "piece_id", updatable = false)
  private Piece piece;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "envelope_id", updatable = false)
  private CashEnvelope envelope;

  @Column(name = "loss_amount", nullable = false, updatable = false)
  private BigDecimal lossAmount;

  /** What happened, as the owner writes it down. */
  @Column(nullable = false, updatable = false)
  private String record;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "opened_by", updatable = false)
  private User openedBy;

  @Column(name = "shown_at", nullable = false, updatable = false)
  private Instant shownAt = Instant.now();

  @Column(name = "worker_answer")
  private String workerAnswer;

  @Column(name = "answered_at")
  private Instant answeredAt;

  @Enumerated(EnumType.STRING)
  private Decision decision;

  @Column(name = "cut_amount", nullable = false)
  private BigDecimal cutAmount = BigDecimal.ZERO;

  @Column(name = "decision_text")
  private String decisionText;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "decided_by")
  private User decidedBy;

  @Column(name = "decided_at")
  private Instant decidedAt;
}
