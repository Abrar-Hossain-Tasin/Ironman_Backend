package com.ironman.service;

import com.ironman.model.MessageState;
import com.ironman.repository.AuthCodeRepository;
import com.ironman.repository.DeliveryLocationRepository;
import com.ironman.repository.LandingPictureRepository;
import com.ironman.repository.OutboxMessageRepository;
import com.ironman.repository.PhoneActionRepository;
import com.ironman.repository.UserSessionRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Deletes what nobody needs any more. Orders, money and history are never deleted, the texts of messages after 90 days. */
@Component
@RequiredArgsConstructor
public class NightlyCleanup {
  private final AuthCodeRepository codes;
  private final UserSessionRepository sessions;
  private final OutboxMessageRepository messages;
  private final PhoneActionRepository phoneActions;
  private final LandingPictureRepository landingPictures;
  private final DeliveryLocationRepository places;
  private final WayService wayService;

  @Scheduled(cron = "0 30 3 * * *", zone = "${app.timezone}")
  @Transactional
  public void run() {
    codes.deleteByCreatedAtBefore(Instant.now().minus(Duration.ofDays(7)));
    messages.deleteOld(Instant.now().minus(Duration.ofDays(90)), List.of(MessageState.waiting, MessageState.failed));
    sessions.deleteOld(Instant.now().minus(Duration.ofDays(30)));
    // A phone that was off for two months would send its taps a second time. The state of the visit refuses them then
    phoneActions.deleteOld(Instant.now().minus(Duration.ofDays(60)), Instant.now().minus(Duration.ofDays(30)));
    landingPictures.deleteUnused(Instant.now().minus(Duration.ofDays(1)));
    places.deleteOld(Instant.now().minus(Duration.ofHours(3)));
    wayService.deleteOld();
  }
}
