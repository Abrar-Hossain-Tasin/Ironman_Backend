package com.ironman.model;

import com.ironman.config.ShopTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Immutable;

/** The shop's numbers. A change is a new version, and an order keeps the version it was booked with. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Immutable
@Table(name = "shop_settings")
public class ShopSettings {
  @Id
  private Integer version;

  /** Off: pickup and return cost nothing. The next two numbers stay for later. Only the owner switches it. */
  @Column(name = "delivery_charge_on", nullable = false)
  private boolean deliveryChargeOn;

  @Column(name = "delivery_charge", nullable = false)
  private BigDecimal deliveryCharge;

  @Column(name = "free_delivery_from", nullable = false)
  private BigDecimal freeDeliveryFrom;

  /** For the third trip and every later one. */
  @Column(name = "extra_trip_charge", nullable = false)
  private BigDecimal extraTripCharge;

  /** The most that the operations admin gives for one order. */
  @Column(name = "credit_limit", nullable = false)
  private BigDecimal creditLimit;

  /** So long a credit can be used. */
  @Column(name = "credit_days", nullable = false)
  private int creditDays;

  /** Coins and small notes for a delivery man in the morning. */
  @Column(name = "change_amount", nullable = false)
  private BigDecimal changeAmount;

  /** So many times its service charge is the most that the shop pays for a lost piece. */
  @Column(name = "loss_factor", nullable = false)
  private int lossFactor;

  /** So long a customer can report a problem. After that the order is closed. */
  @Column(name = "claim_hours", nullable = false)
  private int claimHours;

  /** So long after a report the customer has the written answer. */
  @Column(name = "answer_hours", nullable = false)
  private int answerHours = 48;

  /** So long somebody looks for a missing piece. After that it counts as lost. */
  @Column(name = "search_hours", nullable = false)
  private int searchHours = 48;

  /** So long a delivery man waits at a door where nobody opens. */
  @Column(name = "door_wait_minutes", nullable = false)
  private int doorWaitMinutes = 5;

  /** So many working days until a customer has the money back. */
  @Column(name = "refund_days", nullable = false)
  private int refundDays = 5;

  @Column(name = "default_piece_limit", nullable = false)
  private int defaultPieceLimit;

  /** Whether clothes can come back on the day of the pickup. */
  @Column(name = "same_day_on", nullable = false)
  private boolean sameDayOn;

  @Enumerated(EnumType.STRING)
  @Column(name = "same_day_type", nullable = false)
  private DiscountType sameDayType = DiscountType.percent;

  /** What that costs on top: percent of the work, or taka for an order. */
  @Column(name = "same_day_value", nullable = false)
  private BigDecimal sameDayValue = BigDecimal.ZERO;

  /** So many pieces can come back on the day of their pickup, every day. The shift lead sets it. */
  @Column(name = "same_day_pieces", nullable = false)
  private int sameDayPieces;

  /** 0 is Sunday. Empty: open every day. */
  @Column(name = "weekly_day_off")
  private Integer weeklyDayOff;

  @Column(name = "bkash_number")
  private String bkashNumber;

  /** Empty: nobody has said it yet, so the page does not say it either. */
  @Enumerated(EnumType.STRING)
  @Column(name = "bkash_kind")
  private BkashKind bkashKind;

  @Column(name = "shop_phone")
  private String shopPhone;

  @Column(name = "shop_email")
  private String shopEmail;

  @Enumerated(EnumType.STRING)
  @Column(name = "phone_order_copy", nullable = false)
  private PhoneOrderCopy phoneOrderCopy = PhoneOrderCopy.sms;

  /** Off, until a lawyer has said what the law allows. Only the owner switches it on. */
  @Column(name = "pay_cuts_allowed", nullable = false)
  private boolean payCutsAllowed;

  /** Whether a customer sees on the map how the delivery man comes to the own door. */
  @Column(name = "customer_sees_delivery_man", nullable = false)
  private boolean customersSeeDeliveryMan = true;

  /** Whether the shop knows during the working hours where the delivery men are, also without a visit. They cannot switch it off. */
  @Column(name = "follow_delivery_men", nullable = false)
  private boolean followingDeliveryMen;

  /** Before this moment nobody was followed, so nothing is missing there. Empty: nobody is followed. */
  @Column(name = "following_since")
  private Instant followingSince;

  @Column(name = "follow_from", nullable = false)
  private LocalTime followFrom = LocalTime.of(9, 0);

  @Column(name = "follow_until", nullable = false)
  private LocalTime followUntil = LocalTime.of(22, 0);

  /** Who stays in one place for so long stands in the list of the day. */
  @Column(name = "standing_minutes", nullable = false)
  private int standingMinutes = 20;

  @Column(name = "changed_at", nullable = false)
  private Instant changedAt;

  /** Empty: the first numbers. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "changed_by")
  private User changedBy;

  @Column(nullable = false)
  private String reason;

  /** The same numbers as the start of the next version. */
  public ShopSettings next(User who, String why) {
    var next = new ShopSettings();
    next.version = version + 1;
    next.deliveryChargeOn = deliveryChargeOn;
    next.deliveryCharge = deliveryCharge;
    next.freeDeliveryFrom = freeDeliveryFrom;
    next.extraTripCharge = extraTripCharge;
    next.creditLimit = creditLimit;
    next.creditDays = creditDays;
    next.changeAmount = changeAmount;
    next.lossFactor = lossFactor;
    next.claimHours = claimHours;
    next.answerHours = answerHours;
    next.searchHours = searchHours;
    next.doorWaitMinutes = doorWaitMinutes;
    next.refundDays = refundDays;
    next.defaultPieceLimit = defaultPieceLimit;
    next.sameDayOn = sameDayOn;
    next.sameDayType = sameDayType;
    next.sameDayValue = sameDayValue;
    next.sameDayPieces = sameDayPieces;
    next.weeklyDayOff = weeklyDayOff;
    next.bkashNumber = bkashNumber;
    next.bkashKind = bkashKind;
    next.shopPhone = shopPhone;
    next.shopEmail = shopEmail;
    next.phoneOrderCopy = phoneOrderCopy;
    next.payCutsAllowed = payCutsAllowed;
    next.customersSeeDeliveryMan = customersSeeDeliveryMan;
    next.followingDeliveryMen = followingDeliveryMen;
    next.followingSince = followingSince;
    next.followFrom = followFrom;
    next.followUntil = followUntil;
    next.standingMinutes = standingMinutes;
    next.changedAt = Instant.now();
    next.changedBy = who;
    next.reason = why;
    return next;
  }

  /** What pickup and return cost together below the border. Nothing while the owner has switched it off. */
  public BigDecimal deliveryChargeNow() {
    return deliveryChargeOn ? deliveryCharge : BigDecimal.ZERO;
  }

  /** Before and after the working hours a delivery man is nobody's business. */
  public boolean isFollowedAt(Instant moment) {
    LocalTime time = LocalTime.ofInstant(moment, ShopTime.ZONE);
    return followingDeliveryMen && !time.isBefore(followFrom) && time.isBefore(followUntil);
  }

  /** A day that nobody has changed on its own. */
  public boolean isUsuallyOpen(LocalDate day) {
    return weeklyDayOff == null || weeklyDayOff != day.getDayOfWeek().getValue() % 7;
  }
}
