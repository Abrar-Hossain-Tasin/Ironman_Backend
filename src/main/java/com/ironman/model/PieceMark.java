package com.ironman.model;

import java.util.EnumSet;
import java.util.Set;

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
  typed_by_mistake;

  public static final Set<PieceMark> ASIDE = EnumSet.of(waiting, again_cleaning, again_ironing);
  public static final Set<PieceMark> NEVER_HERE = EnumSet.of(not_handed_over, typed_by_mistake);
  public static final Set<PieceMark> NOT_HERE = EnumSet.of(missing, lost, not_handed_over, typed_by_mistake);
}
