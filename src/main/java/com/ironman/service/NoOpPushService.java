package com.ironman.service;

import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** The test sender for the app. The office reads the message on the page "Messages", and nobody else gets it. */
@Slf4j
@Service
@ConditionalOnMissingBean(value = PushService.class, ignored = NoOpPushService.class)
@ConditionalOnProperty(name = "app.push.enabled", havingValue = "false", matchIfMissing = true)
public class NoOpPushService implements PushService {
  @Override
  public boolean works() {
    return false;
  }

  @Override
  public boolean reaches(UUID person) {
    return false;
  }

  @Override
  public void send(UUID person, String title, String body, UUID order) {
    log.info("App message not sent, Firebase is not switched on ({} characters)", body.length());
  }
}
