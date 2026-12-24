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

/** Money that moved inside the shop's own places: change for a delivery man, money to the bank. A mistake is moved back with a new one. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "money_transfers")
public class MoneyTransfer {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(name = "from_place", nullable = false, updatable = false)
  private MoneyPlace fromPlace;

  @Enumerated(EnumType.STRING)
  @Column(name = "to_place", nullable = false, updatable = false)
  private MoneyPlace toPlace;

  /** The delivery man who gets change. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "person_id", updatable = false)
  private User person;

  @Column(nullable = false, updatable = false)
  private BigDecimal amount;

  @Column(nullable = false, updatable = false)
  private String reason;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "made_by", updatable = false)
  private User madeBy;

  @Column(name = "made_at", nullable = false, updatable = false)
  private Instant madeAt = Instant.now();

  @Column(name = "business_day", nullable = false, updatable = false)
  private LocalDate businessDay = ShopTime.today();
}
