package com.ironman.dto.payment;

public enum PaymentState {
  received,
  /** A bKash number that nobody has looked up yet. */
  to_check,
  not_found,
  struck_out
}
