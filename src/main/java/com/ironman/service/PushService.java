package com.ironman.service;

import java.util.UUID;

/** Sends a message to the app: {@link FirebasePushService}, or {@link NoOpPushService} as long as there is no account for it. */
public interface PushService {
  /** Nobody got it: this person has no phone with the app any more. */
  class NoPhoneException extends RuntimeException {
    public NoPhoneException() {
      super("There is no phone with the app any more");
    }
  }

  /** Whether a message would arrive. */
  boolean works();

  /** Whether this person is signed in with the app and has allowed messages. */
  boolean reaches(UUID person);

  /**
   * Goes to every phone of this person.
   *
   * @param order what it is about, or nothing
   * @throws NoPhoneException if none of them has the app any more
   */
  void send(UUID person, String title, String body, UUID order);
}
