package com.ironman.service;

/**
 * Sends an SMS. Every SMS costs money, so today only codes go out this way. The class of the SMS
 * company replaces {@link NoOpSmsService} as soon as the shop has an account there.
 */
public interface SmsService {
  /** Whether an SMS would arrive. */
  boolean works();

  void send(String phone, String message);
}
