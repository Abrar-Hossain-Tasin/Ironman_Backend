package com.ironman.model;

/** Where the washing and ironing, or the dry cleaning, of an order is. */
public enum PartStep {
  /** The bag has not been opened yet. */
  waiting,
  sorted,
  cleaning,
  ironing,
  final_check,
  ready
}
