package com.ironman.config;

/** One text for every reason, so that nobody learns whether a code was sent at all. */
public class WrongCodeException extends BadRequestException {
  /** The same words for every reason. Otherwise somebody could find out which phone numbers have an account. */
  public WrongCodeException() {
    super("This code is not right, or it does not work any more. A code works for 10 minutes and for five tries. Check it, or ask for a new one.");
  }
}
