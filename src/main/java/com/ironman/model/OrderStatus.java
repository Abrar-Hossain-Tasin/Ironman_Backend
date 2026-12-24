package com.ironman.model;

import java.util.EnumSet;
import java.util.Set;

/** Section 2 of REQUIREMENTS.md. While the clothes are in the shop, it is the step of the slowest part. */
public enum OrderStatus {
  booked,
  pickup_planned,
  on_the_way_to_pickup,
  picked_up,
  in_shop,
  sorted,
  cleaning,
  ironing,
  final_check,
  ready,
  delivery_planned,
  out_for_delivery,
  delivered,
  closed,
  cancelled;

  public static final Set<OrderStatus> BEFORE_PICKUP = EnumSet.of(booked, pickup_planned, on_the_way_to_pickup);
  public static final Set<OrderStatus> IN_THE_SHOP = EnumSet.range(in_shop, ready);
  public static final Set<OrderStatus> NOT_READY = EnumSet.range(booked, final_check);
  public static final Set<OrderStatus> OVER = EnumSet.of(delivered, closed, cancelled);
}
