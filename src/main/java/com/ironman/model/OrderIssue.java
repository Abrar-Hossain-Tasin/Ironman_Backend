package com.ironman.model;

import com.ironman.config.BadRequestException;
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
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A report about an order, or a piece that counts as lost. The answer of the owner is final: the database refuses to change it. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "order_issues")
public class OrderIssue {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id", updatable = false)
  private LaundryOrder order;

  /** Money is only possible for a piece. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "piece_id", updatable = false)
  private Piece piece;

  /** Empty: the system, for a piece that nobody found for 48 hours. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "reported_by", updatable = false)
  private User reportedBy;

  @Enumerated(EnumType.STRING)
  @Column(name = "issue_type", nullable = false, updatable = false)
  private IssueType type;

  @Column(nullable = false, updatable = false)
  private String description;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "answer_due_at", nullable = false)
  private Instant answerDueAt;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private IssueStatus status = IssueStatus.open;

  /** What the customer paid for the piece once. */
  @Column(name = "customer_price")
  private BigDecimal customerPrice;

  @Column(name = "piece_age_months")
  private Integer pieceAgeMonths;

  @Column(name = "limit_amount")
  private BigDecimal limitAmount;

  @Enumerated(EnumType.STRING)
  @Column(name = "proposed_solution")
  private ClaimSolution proposedSolution;

  @Column(name = "proposed_amount")
  private BigDecimal proposedAmount;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "proposed_by")
  private User proposedBy;

  @Column(name = "proposed_at")
  private Instant proposedAt;

  @Enumerated(EnumType.STRING)
  private ClaimSolution solution;

  @Column(name = "decided_amount")
  private BigDecimal decidedAmount;

  /** The written answer to the customer. Before the decision it is the draft of the operations admin. */
  @Column(name = "resolution_notes")
  private String resolutionNotes;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "resolved_by")
  private User resolvedBy;

  @Column(name = "resolved_at")
  private Instant resolvedAt;

  @Column(name = "withdrawn_at")
  private Instant withdrawnAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "withdrawn_by")
  private User withdrawnBy;

  @Column(name = "withdrawn_reason")
  private String withdrawnReason;

  @Version
  private int version;

  public boolean isOpen() {
    return status == IssueStatus.open || status == IssueStatus.in_review;
  }

  /** Money that the owner has promised for it. */
  public boolean isToPay() {
    return status == IssueStatus.resolved && solution == ClaimSolution.money && withdrawnAt == null;
  }

  public void decide(ClaimSolution what, BigDecimal amount, String answer, User who) {
    if (!isOpen()) {
      throw new BadRequestException("This is decided already.");
    }
    status = what == ClaimSolution.nothing ? IssueStatus.rejected : IssueStatus.resolved;
    solution = what;
    decidedAmount = what == ClaimSolution.money ? amount : null;
    resolutionNotes = answer;
    resolvedBy = who;
    resolvedAt = Instant.now();
  }

  public void withdraw(User who, String why) {
    withdrawnAt = Instant.now();
    withdrawnBy = who;
    withdrawnReason = why;
  }
}
