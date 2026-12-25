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
import lombok.Setter;

/** The office has dealt with everything that was found on a piece during the work until this moment. It is never changed. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "finding_decisions")
public class FindingDecision {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "piece_id")
  private Piece piece;

  @Column(name = "customer_told", nullable = false)
  private boolean customerTold;

  /** Told: the customer reads them. Not told: why, only for the office. */
  @Column(nullable = false)
  private String words;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "decided_by")
  private User decidedBy;

  @Column(name = "decided_at", nullable = false)
  private Instant decidedAt = Instant.now();
}
