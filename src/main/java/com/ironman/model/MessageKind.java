package com.ironman.model;

import java.time.Duration;
import lombok.Getter;

/** What a message is about. Every SMS costs money, so only what a customer has to know at once goes out that way. */
@Getter
public enum MessageKind {
  // About an order
  booked("order_created"),
  pickup_planned("pickup"),
  return_planned("delivery_planned"),
  on_the_way("delivery", true, Duration.ofMinutes(15)),
  /** Almost at the door. Only in the app, because a mail is read when he has gone. */
  near("delivery", false, Duration.ofMinutes(10)),
  count("order_status", true),
  new_time("order_status", true),
  cancelled("order_status", true),
  nobody_home("order_status", true),
  not_paid("payment", true),
  pieces("order_status", true),
  /** Photos of the condition before the work. */
  condition("order_status"),
  /** May we risk something with a stain? */
  question("order_status", true),
  ready("order_status"),
  delivered("order_status"),
  payment("payment", true),
  payment_not_found("payment", true),
  pay_later("payment"),
  /** Money back to the customer. */
  refund("payment", true),
  /** Something off the next order. */
  credit("payment"),
  /** What a customer has done alone. The message is only a copy. */
  own_change("order_status"),
  complaint("issue_updated"),
  /** What the shop says about a report, or about a piece that is lost. */
  answer("issue_updated", true),
  /** Cancelled after the pickup. */
  stopped("order_status", true),

  // For the office
  /** Waits for the owner. */
  decide("decision"),
  /** Money that has to go back to a customer. */
  give_back("payment"),
  /** A bKash number that somebody has to look up. */
  to_check("payment"),
  /** About the pay of somebody else. */
  staff_pay("payment"),

  /** A delivery man's phone has sent something that did not fit any more. */
  late_tap("stop"),

  /** No place comes from a delivery man's phone any more. */
  no_place("stop"),

  // For the people who do the work
  visits("stop"),
  bag("bag"),
  ironing("ironing"),
  stain("stain"),
  /** Envelopes and change. */
  cash("payment"),
  /** The own pay. */
  wage("payment"),

  // Not about an order
  account("account"),
  news("broadcast");

  /** The word for the bell on the website. */
  private final String bell;
  private final boolean sms;
  /** After this time nobody needs it any more. */
  private final Duration usefulFor;

  MessageKind(String bell) {
    this(bell, false);
  }

  MessageKind(String bell, boolean sms) {
    this(bell, sms, null);
  }

  MessageKind(String bell, boolean sms, Duration usefulFor) {
    this.bell = bell;
    this.sms = sms;
    this.usefulFor = usefulFor;
  }
}
