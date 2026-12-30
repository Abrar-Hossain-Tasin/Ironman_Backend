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
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The packer accepted a piece or sent it back. These rows are what the ironers are paid for. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "piece_checks")
public class PieceCheck {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "piece_id")
  private Piece piece;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private CheckResult result;

  @Column(nullable = false)
  private int round;

  /** cleaning or ironing, only for a piece that goes back. */
  @Enumerated(EnumType.STRING)
  @Column(name = "send_to")
  private PartStep sendTo;

  private String reason;

  /** Empty: nobody has ironed it. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ironer_id")
  private User ironer;

  /** Only for an ironed piece that goes back. If it was not the ironer's fault, the ironing is paid. */
  @Column(name = "ironer_at_fault")
  private Boolean ironerAtFault;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "checked_by")
  private User checkedBy;

  @Column(name = "checked_at", nullable = false)
  private Instant checkedAt;

  @Column(name = "business_day", nullable = false)
  private LocalDate businessDay;

  @Column(name = "saved_at", nullable = false)
  private Instant savedAt = Instant.now();

  /** Only for a piece that goes back: when the packer had put it on the table. Empty: he had not ticked it. */
  @Column(name = "arrived_before", updatable = false)
  private Instant arrivedBefore;

  /** A wrong tap is struck out and entered again. */
  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;

  @Column(name = "struck_reason")
  private String struckReason;

  public PieceCheck(Piece piece, CheckResult result, User who, Instant when) {
    this.piece = piece;
    this.result = result;
    this.round = piece.getRound();
    this.ironer = piece.ironedBy();
    this.checkedBy = who;
    this.checkedAt = when;
    this.businessDay = ShopTime.dayOf(when);
  }

  public void strike(User who, String why) {
    this.struckAt = Instant.now();
    this.struckBy = who;
    this.struckReason = why;
  }
}
