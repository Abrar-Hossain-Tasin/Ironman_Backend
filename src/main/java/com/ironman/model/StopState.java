package com.ironman.model;

import java.util.EnumSet;
import java.util.Set;

public enum StopState {
  /** Nobody has it yet. */
  open,
  /** A delivery man has it. */
  planned,
  on_the_way,
  arrived,
  done,
  nobody_home,
  /** The parcel went back to the shop, because it was not paid in full. */
  not_paid,
  cancelled;

  /** Until then a visit can be moved. */
  public static final Set<StopState> NOT_BEGUN = EnumSet.of(open, planned);
  public static final Set<StopState> NOT_FINISHED = EnumSet.of(open, planned, on_the_way, arrived);
  /** It did not work out, so there is another trip. */
  public static final Set<StopState> MISSED = EnumSet.of(nobody_home, not_paid);
}
