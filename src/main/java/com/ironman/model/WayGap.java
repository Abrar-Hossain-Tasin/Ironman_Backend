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

/** From here on no place came. Open as long as none has come again. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "way_gaps")
public class WayGap {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "delivery_man_id", updatable = false)
  private User deliveryMan;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private GapReason reason;

  @Column(name = "began_at", nullable = false)
  private Instant beganAt;

  @Column(name = "ended_at")
  private Instant endedAt;

  /** Empty: the office had heard about another one only a moment earlier. */
  @Column(name = "told_at")
  private Instant toldAt;
}
