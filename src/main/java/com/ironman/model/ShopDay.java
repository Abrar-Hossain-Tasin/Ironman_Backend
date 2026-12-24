package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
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

  @Version
  private int version;
}
