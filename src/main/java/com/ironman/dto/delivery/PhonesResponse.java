package com.ironman.dto.delivery;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The phones of the delivery men, and what they did that did not fit. */
public record PhonesResponse(List<Phone> phones, List<LateTapResponse> toCheck) {

  /**
   * @param lastHeardFrom when the app asked for something the last time. Empty: he has not signed in with the app
   * @param openVisits    of today and the days before
   */
  public record Phone(UUID personId, String name, String phone, Instant lastHeardFrom, String appVersion, String device, long openVisits,
                      long toCheck) {}
}
