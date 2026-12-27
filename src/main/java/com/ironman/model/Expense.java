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
import org.hibernate.annotations.Formula;

/** Money that went out: soap, petrol, wages. A wrong entry is struck out with a reason and stays in the list. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "expenses")
public class Expense {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  /** A code of the list "expense", see {@link ListWord}. */
  @Column(nullable = false, updatable = false)
  private String kind;

  /** Of a new row {@link com.ironman.service.ExpenseService} sets both names. */
  @Formula("(select w.name from app.list_words w where w.list = 'expense' and w.code = kind)")
  private String kindName;

  @Formula("(select w.name_bn from app.list_words w where w.list = 'expense' and w.code = kind)")
  private String kindNameBn;

  @Column(nullable = false, updatable = false)
  private String description;

  @Column(nullable = false, updatable = false)
  private BigDecimal amount;

  @Enumerated(EnumType.STRING)
  @Column(name = "paid_from", nullable = false, updatable = false)
  private MoneyPlace paidFrom;

  /** Only for a shortage: on whose name it stood. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "cash_holder_id", updatable = false)
  private User cashHolder;

  /** Who got the money. */
  @Column(name = "taken_by_name", nullable = false, updatable = false)
  private String takenByName;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "taken_by_id", updatable = false)
  private User takenBy;

  /** For wages. */
  @Column(name = "period_from", updatable = false)
  private LocalDate periodFrom;

  @Column(name = "period_to", updatable = false)
  private LocalDate periodTo;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "paid_by", updatable = false)
  private User paidBy;

  @Column(name = "paid_at", nullable = false, updatable = false)
  private Instant paidAt = Instant.now();

  @Column(name = "business_day", nullable = false, updatable = false)
  private LocalDate businessDay = ShopTime.today();

  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;

  @Column(name = "struck_reason")
  private String struckReason;

  @Column(name = "struck_day")
  private LocalDate struckDay;

  /** Only for wages: the person says so. */
  @Column(name = "received_at")
  private Instant receivedAt;

  @Column(name = "not_received_at")
  private Instant notReceivedAt;

  @Column(name = "not_received")
  private String notReceived;

  public void strikeOut(User who, String reason) {
    struckAt = Instant.now();
    struckBy = who;
    struckReason = reason;
    struckDay = ShopTime.today();
  }
}
