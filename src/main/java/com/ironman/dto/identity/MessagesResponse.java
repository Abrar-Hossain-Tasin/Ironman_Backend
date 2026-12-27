package com.ironman.dto.identity;

import java.util.List;

/** The words of all messages that a customer can get. */
public record MessagesResponse(List<Occasion> occasions) {
  /**
   * @param name for the office, in English
   * @param sms  customers without the app get it by SMS, and that costs money
   */
  public record Occasion(String name, boolean sms, List<Line> lines) {}

  /**
   * One sentence. It has {0} and {1} where the system writes something in.
   *
   * @param title        the headline of the message
   * @param places       what stands for {0}, {1} and so on, in English
   * @param standard     how the system says it, in both languages
   * @param own          how the office says it. Empty: as the system
   */
  public record Line(String key, boolean title, List<String> places, String standard, String standardBn, String own, String ownBn) {}
}
