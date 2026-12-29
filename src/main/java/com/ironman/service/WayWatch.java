package com.ironman.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Notices every minute if nothing comes from the phone of a delivery man any more. */
@Slf4j
@Component
@RequiredArgsConstructor
public class WayWatch {
  private final WayService wayService;

  @Scheduled(cron = "40 * * * * *", zone = "${app.timezone}")
  public void run() {
    for (var man : wayService.whoIsFollowedNow()) {
      try {
        wayService.lookForSilence(man);
      } catch (RuntimeException ex) {
        // His phone reported something in this moment. The next minute looks again
        log.warn("The place of delivery man {} was not checked: {}", man, ex.getClass().getSimpleName());
      }
    }
  }
}
