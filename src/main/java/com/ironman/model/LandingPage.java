package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** How the landing page behaves. There is only one row. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "landing_page")
public class LandingPage {
  public static final int ONLY = 1;

  @Id
  private int id = ONLY;

  /** False: the page begins without its top. The slides wait until it is switched on again. */
  @Column(name = "hero_shown", nullable = false)
  private boolean heroShown = true;

  /** False: only the first slide is shown, and it stands still. */
  @Column(name = "hero_moves", nullable = false)
  private boolean heroMoves;

  @Column(name = "changed_by")
  private UUID changedBy;
}
