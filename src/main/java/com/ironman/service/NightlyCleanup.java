package com.ironman.service;

import com.ironman.repository.AuthCodeRepository;
import com.ironman.repository.UserSessionRepository;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Deletes what nobody needs any more. Orders, money and history are never deleted. */
@Component
@RequiredArgsConstructor
public class NightlyCleanup {
  private final AuthCodeRepository codes;
  private final UserSessionRepository sessions;

  @Scheduled(cron = "0 30 3 * * *", zone = "${app.timezone}")
  @Transactional
  public void run() {
    codes.deleteByCreatedAtBefore(Instant.now().minus(Duration.ofDays(7)));
    sessions.deleteOld(Instant.now().minus(Duration.ofDays(30)));
  }
}
