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
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The washing and ironing of an order, or its dry cleaning. The two move on their own. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "order_parts")
public class OrderPart {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id")
  private LaundryOrder order;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PartKind kind;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PartStep step = PartStep.waiting;

  /** Who has it, or had it last. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ironer_id")
  private User ironer;

  @Column(name = "step_since", nullable = false)
  private Instant stepSince = Instant.now();

  @Version
  private int version;
}
