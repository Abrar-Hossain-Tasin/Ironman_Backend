package com.ironman.model;

/** The ten roles. What each of them may do stands in {@link com.ironman.config.Right}. */
public enum UserRole {
  customer,
  delivery_man,
  shift_lead,
  stain_expert,
  ironer,
  packer,
  /** Has a name for the history, but no password and no screen. */
  washer,
  operations_admin,
  accounts_admin,
  owner;

  /** Only the owner makes somebody one of these, or changes such an account. */
  public boolean isAdmin() {
    return this == operations_admin || this == accounts_admin || this == owner;
  }
}
