package com.ironman.model;

/** Only a piece that is not where its order is has a mark. */
public enum PieceMark {
  /** For the customer's answer. */
  waiting,
  again_cleaning,
  again_ironing,
  /** Goes back untouched. */
  refused,
  missing,
  lost,
  /** The count was wrong, it never came. */
  not_handed_over,
  /** Its count was struck out, it never was in this order. */
  typed_by_mistake
}
