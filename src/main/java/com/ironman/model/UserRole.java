package com.ironman.model;

import java.util.Arrays;
import java.util.List;

/**
 * The roles that come with the system. What each of them may do stands in {@link com.ironman.config.Right}, until the owner
 * ticks something else, see {@link WorkRole}. A person can have more than one, see {@link User#getMoreRoles}.
 */
public enum UserRole {
  customer,
  delivery_man,
  shift_lead,
  stain_expert,
  ironer,
  packer,
  /** With a password there is a screen. Without one it is only a name, and the shift lead marks the washing. */
  washer,
  operations_admin,
  accounts_admin,
  owner,
  /** Works here, but has only roles that the owner made. */
  staff;

  /** Everybody who works here. */
  public static final List<UserRole> STAFF = Arrays.stream(values()).filter(role -> role != customer).toList();
}
