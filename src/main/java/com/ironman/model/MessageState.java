package com.ironman.model;

/** "failed" waits for somebody in the office, "dropped" came too late to be of any use. */
public enum MessageState {
  waiting,
  done,
  failed,
  dropped
}
