package com.ironman.config;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The shop's days begin and end in Dhaka, wherever the server stands. */
public final class ShopTime {
  public static final ZoneId ZONE = ZoneId.of("Asia/Dhaka");

  private static final DateTimeFormatter TEXT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

  private static final DateTimeFormatter TEXT_WITH_TIME = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH);

  private ShopTime() {}

  public static LocalDate today() {
    return LocalDate.now(ZONE);
  }

  /** "25 Mar 2027", for messages. */
  public static String text(LocalDate day) {
    return TEXT.format(day);
  }

  /** "25 Mar 2027, 6:30 pm" */
  public static String textWithTime(Instant moment) {
    return TEXT_WITH_TIME.format(moment.atZone(ZONE)).replace("AM", "am").replace("PM", "pm");
  }

  /** "10 am – 12 pm", as the pages write it. */
  public static String hours(LocalTime from, LocalTime to) {
    return hour(from) + " – " + hour(to);
  }

  private static String hour(LocalTime time) {
    return (time.getHour() + 11) % 12 + 1 + (time.getMinute() == 0 ? "" : ":%02d".formatted(time.getMinute())) + (time.getHour() < 12 ? " am" : " pm");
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
