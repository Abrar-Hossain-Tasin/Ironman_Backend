package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A day of the shop. The database makes the row with the first order or visit of that day. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "shop_days")
public class ShopDay {
  @Id
  private LocalDate day;

  @Column(name = "is_open", nullable = false)
  private boolean open = true;

  @Column(name = "closed_note")
  private String closedNote;

  /** So many pieces can be finished for this return day. */
  @Column(name = "piece_limit", nullable = false)
  private int pieceLimit;

  /** From then on nothing about the money of this day changes. */
  @Column(name = "books_closed_at")
  private Instant booksClosedAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "books_closed_by")
  private User booksClosedBy;

  @Column(name = "closing_note")
  private String closingNote;

  @Version
  private int version;

  public void closeBooks(User who, String note) {
    booksClosedAt = Instant.now();
    booksClosedBy = who;
    closingNote = note;
  }
}
