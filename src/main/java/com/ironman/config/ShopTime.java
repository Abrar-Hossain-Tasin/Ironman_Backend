package com.ironman.config;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

/** The shop's days begin and end in Dhaka, wherever the server stands. */
public final class ShopTime {
  public static final ZoneId ZONE = ZoneId.of("Asia/Dhaka");

  private ShopTime() {}

  public static LocalDate today() {
    return LocalDate.now(ZONE);
  }

  public static LocalDate dayOf(Instant moment) {
    return LocalDate.ofInstant(moment, ZONE);
  }

  public static Instant at(LocalDate day, LocalTime time) {
    return day.atTime(time).atZone(ZONE).toInstant();
  }

  public static Instant startOf(LocalDate day) {
    return at(day, LocalTime.MIN);
  }
}
