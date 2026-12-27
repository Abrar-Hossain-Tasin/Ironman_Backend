package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A time in which the delivery men visit customers, the same every day. Its hours never change, because visits are booked for them: other hours are a new row. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "time_windows")
public class TimeWindow {
  @Id
  private Integer id;

  @Column(name = "starts_at", nullable = false)
  private LocalTime startsAt;

  @Column(name = "ends_at", nullable = false)
  private LocalTime endsAt;

  /** Pickups and deliveries together. */
  @Column(name = "max_stops", nullable = false)
  private int maxStops;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;
}
