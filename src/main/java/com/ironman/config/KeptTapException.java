package com.ironman.config;

import lombok.Getter;

/** A step that was done without internet and did not fit any more. The office has it on its list. */
@Getter
public class KeptTapException extends RuntimeException {
  /** The rule of the database that was broken, if it was one. */
  private final String rule;

  public KeptTapException(String message, String rule) {
    super(message);
    this.rule = rule;
  }
}
