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
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** What the office wants to know about a report, and what the customer says. Both stay as they were written. */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "issue_questions")
public class IssueQuestion {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "issue_id")
  private OrderIssue issue;

  @Column(nullable = false)
  private String question;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "asked_by")
  private User askedBy;

  @Column(name = "asked_at", nullable = false)
  private Instant askedAt = Instant.now();

  /** Empty: still open. */
  private String answer;

  /** The customer, or the office after a call. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "answered_by")
  private User answeredBy;

  @Column(name = "answered_at")
  private Instant answeredAt;

  public IssueQuestion(OrderIssue issue, String question, User askedBy) {
    this.issue = issue;
    this.question = question;
    this.askedBy = askedBy;
  }

  public void answered(String words, User who) {
    answer = words;
    answeredBy = who;
    answeredAt = Instant.now();
  }
}
