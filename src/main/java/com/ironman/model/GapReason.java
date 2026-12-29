package com.ironman.model;

/** Why no place comes from the phone of a delivery man. */
public enum GapReason {
  /** The location of the whole phone. */
  switched_off,
  /** The app may not read it any more. */
  not_allowed,
  /** Another app makes the place up. */
  fake,
  /** Nobody knows: no internet, the phone is off, or the app was closed. */
  silent
}
