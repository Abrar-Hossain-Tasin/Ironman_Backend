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
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The customer is asked before something is risked. While it is open, the piece lies aside. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "piece_questions")
public class PieceQuestion {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "piece_id")
  private Piece piece;

  @Column(nullable = false)
  private String question;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "asked_by")
  private User askedBy;

  @Column(name = "asked_at", nullable = false)
  private Instant askedAt = Instant.now();

  @Column(name = "answer_due_at", nullable = false)
  private Instant answerDueAt;

  /** Empty: still open. */
  @Enumerated(EnumType.STRING)
  private StainAnswer answer;

  /** The customer, or the office after a call. Empty: nobody has answered in time. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "answered_by")
  private User answeredBy;

  @Column(name = "answered_at")
  private Instant answeredAt;

  public void answered(StainAnswer answer, User who) {
    this.answer = answer;
    this.answeredBy = who;
    this.answeredAt = Instant.now();
  }
}
