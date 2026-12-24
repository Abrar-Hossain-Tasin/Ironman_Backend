package com.ironman.service;

/**
 * Sends an SMS: codes for signing in, and what a customer has to know at once. The class of the SMS company
 * replaces {@link NoOpSmsService} as soon as the shop has an account there. It needs a time limit for every call.
 */
public interface SmsService {
  /** Whether an SMS would arrive. */
  boolean works();

  /** Ends with an exception if the SMS company does not take it. */
  void send(String phone, String message);
}
