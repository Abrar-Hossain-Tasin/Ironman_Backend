package com.ironman.model;

/** How a customer without the app gets the copy of an order that the office booked in a call. An SMS costs money, so the office chooses. */
public enum PhoneOrderCopy {
  sms, email, none
}
