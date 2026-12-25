package com.ironman.model;

/** How far a piece was when the customer cancelled after the pickup. */
public enum DoneWhenStopped {
  /** Costs its price. */
  finished,
  /** Washed, but not ironed. Costs the price of "Wash". */
  washed,
  /** Costs nothing. */
  nothing
}
