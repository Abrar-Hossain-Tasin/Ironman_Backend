package com.ironman.model;

/** What became of the promise to bring the clothes back on the day of the pickup. As long as there is none, the promise runs. */
public enum SameDayResult {
  /** They came back in time, or the customer wanted them later. The extra price stays. */
  stays,
  /** They came later because of the shop. The extra price is off the bill. */
  off
}
