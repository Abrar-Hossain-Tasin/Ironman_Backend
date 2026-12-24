package com.ironman.model;

/** Why the office has to look at a tap that came late. */
public enum ToCheck {
  stop_was_moved,
  not_possible,
  /** The step counts, but the phone showed the customer another amount than ours. */
  total_differs
}
