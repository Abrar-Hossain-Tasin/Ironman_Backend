package com.ironman.service;

import java.util.UUID;

/**
 * Sends a message to the app. The class of the real sender (part 2) replaces {@link NoOpPushService}.
 */
public interface PushService {
  /** Whether a message would arrive. */
  boolean works();

  /** @param order what it is about, or nothing */
  void send(UUID person, String title, String body, UUID order);
}
