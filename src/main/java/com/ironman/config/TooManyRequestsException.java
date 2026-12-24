package com.ironman.config;

import java.time.Duration;
import lombok.Getter;

@Getter
public class TooManyRequestsException extends RuntimeException {
  private final transient Duration waitTime;

  public TooManyRequestsException(String message, Duration waitTime) {
    super(message);
    this.waitTime = waitTime;
  }
}
