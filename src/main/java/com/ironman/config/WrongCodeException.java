package com.ironman.config;

/** One text for every reason, so that nobody learns whether a code was sent at all. */
public class WrongCodeException extends BadRequestException {
  public WrongCodeException() {
    super("This code is not right, or it is too old. Check it, or ask for a new one.");
  }
}
