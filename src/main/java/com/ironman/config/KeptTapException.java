package com.ironman.config;

/** A tap that came too late to be done. The shop has it, so the phone need not send it again. */
public class KeptTapException extends RuntimeException {
  public KeptTapException(String message) {
    super(message);
  }
}
