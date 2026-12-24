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
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A part of the town that the shop serves. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "areas")
public class Area {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(nullable = false, unique = true)
  private String name;

  @Column(name = "name_bn", nullable = false, unique = true)
  private String nameBn;

  /** New visits in this area go to this person first. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "usual_delivery_man_id")
  private User usualDeliveryMan;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @Column(name = "display_order", nullable = false)
  private int displayOrder;
}
