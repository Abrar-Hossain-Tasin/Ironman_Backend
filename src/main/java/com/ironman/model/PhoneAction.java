package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * One tap of a delivery man. The phone makes the id and sends it again with every retry, so the same
 * tap counts once. The row is saved together with the work.
 */
@Getter
@NoArgsConstructor
@Entity
@Immutable
@Table(name = "client_actions")
public class PhoneAction {
  @Id
  private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(nullable = false)
  private String action;

  @Column(name = "stop_id")
  private UUID stopId;
}
