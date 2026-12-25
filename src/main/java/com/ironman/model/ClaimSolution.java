package com.ironman.model;

/** What the customer gets for a piece that was lost, damaged or mixed up. */
public enum ClaimSolution {
  repair,
  replacement,
  /** A wrong piece goes back, the right one comes. The price of the work becomes a credit. */
  exchange,
  /** What the piece is worth today, up to the limit, and the price of the work. */
  money,
  nothing
}
