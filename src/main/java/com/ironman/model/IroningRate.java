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

/** What an ironer gets for one piece of a cloth type, from a moment on. Set by the owner. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "ironing_rates")
public class IroningRate {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "clothing_type_id")
  private ClothingType clothingType;

  @Column(nullable = false)
  private BigDecimal rate;

  @Column(name = "effective_from", nullable = false)
  private Instant effectiveFrom;

  /** Empty: this is the one that counts now. */
  @Column(name = "effective_to")
  private Instant effectiveTo;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "set_by")
  private User setBy;

  @Column(nullable = false)
  private String reason;
}
