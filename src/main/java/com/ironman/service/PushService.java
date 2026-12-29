package com.ironman.service;

import com.ironman.model.MessageKind;
import java.util.UUID;

/** Sends a message to the app: {@link FirebasePushService}, or {@link NoOpPushService} as long as there is no account for it. */
public interface PushService {
  /** Nobody got it: this person has no phone with the app any more. */
  class NoPhoneException extends RuntimeException {
    public NoPhoneException() {
      super("There is no phone with the app any more");
    }
  }

  /**
   * The last four tell the app which page a tap opens.
   *
   * @param id    the same message at the bell, or nothing
   * @param order what it is about, or nothing
   * @param piece the single piece of this order, or nothing
   */
  record Message(String title, String body, UUID id, MessageKind kind, UUID order, UUID piece) {}

  /** Whether a message would arrive. */
  boolean works();

  /** Whether this person is signed in with the app and has allowed messages. */
  boolean reaches(UUID person);

  /**
   * Goes to every phone of this person.
   *
   * @throws NoPhoneException if none of them has the app any more
   */
  void send(UUID person, Message message);
}
