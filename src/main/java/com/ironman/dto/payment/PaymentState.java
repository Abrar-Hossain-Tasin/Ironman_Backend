package com.ironman.dto.payment;

public enum PaymentState {
  received,
  /** A bKash number that nobody has looked up yet, or cash that came with a step that did not fit. */
  to_check,
  not_found,
  struck_out
}
