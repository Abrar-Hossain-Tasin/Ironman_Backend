package com.ironman.config;

import static com.ironman.model.UserRole.accounts_admin;
import static com.ironman.model.UserRole.customer;
import static com.ironman.model.UserRole.delivery_man;
import static com.ironman.model.UserRole.ironer;
import static com.ironman.model.UserRole.operations_admin;
import static com.ironman.model.UserRole.owner;
import static com.ironman.model.UserRole.packer;
import static com.ironman.model.UserRole.shift_lead;
import static com.ironman.model.UserRole.stain_expert;
import static com.ironman.model.UserRole.washer;

import com.ironman.model.UserRole;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * What somebody may do. Every address names one of these with {@link Needs}. The website gets the names
 * of a person's rights and shows only what they may open.
 *
 * <p>The roles beside each right are the standard: the table of section 1 of REQUIREMENTS.md. The owner can
 * tick something else for a role, see {@link WorkList}. So never ask here what a person may do, but
 * {@link com.ironman.service.PrincipalService#may} or {@link com.ironman.service.RightsService}.
 *
 * <p>This is the first check. Whether a record is the person's own is the second one, where it is
 * loaded, for example in {@link com.ironman.service.OrderAccess}.
 */
public enum Right {
  /** Everybody, also without signing in. */
  OPEN,
  /** The own account and the own messages. */
  OWN_ACCOUNT(customer, delivery_man, shift_lead, stain_expert, ironer, packer, washer, operations_admin, accounts_admin, owner),

  /** The own pay. Everybody who works here and signs in. */
  OWN_PAY(delivery_man, shift_lead, stain_expert, ironer, packer, washer, operations_admin, accounts_admin, owner),

  /** Book, pay, review. The only right that the owner does not have. */
  BOOK(customer),
  /** Leave, and take name, phone number and address along. */
  DELETE_ACCOUNT(customer),
  ASK_PRICE(customer, operations_admin, owner),
  /** Customers only their own orders. */
  SEE_ORDER(customer, operations_admin, accounts_admin, owner),
  /** What is in an order and what is still due. Customers their own, delivery men their stops. */
  SEE_PARCEL(customer, delivery_man, operations_admin, accounts_admin, owner),
  SEE_ADDRESS(customer, delivery_man, operations_admin, owner),
  /** Move or cancel before the pickup. Customers only their own orders. */
  CHANGE_ORDER(customer, operations_admin, owner),
  /** Something is damaged, missing or wrong. The office writes it down for somebody who calls. */
  REPORT(customer, operations_admin, owner),
  /** Say yes or no when a stain is risky. The office does it for somebody who calls. */
  ANSWER_QUESTION(customer, operations_admin, owner),
  /** Customers of their own orders, delivery men of their stops. */
  SEE_PHOTO(customer, delivery_man, shift_lead, stain_expert, ironer, packer, washer, operations_admin, accounts_admin, owner),
  /** Where the delivery man of an order is now. */
  FOLLOW_DELIVERY(customer, operations_admin, owner),

  /** The own stops, and the money of the own stops. */
  DELIVER(delivery_man, owner),
  /** The own work in the shop. */
  SHOP_WORK(shift_lead, stain_expert, ironer, packer, washer, owner),
  /** Take the bags in, open them, move the orders on, and give work to the ironers. */
  LEAD_SHOP(shift_lead, owner),
  /** Write down how a piece looks before the work, ask the customer about a stain, refuse a piece. */
  CONDITION(stain_expert, shift_lead, owner),
  /** A single piece that goes its own way is done. Ironers only their own, washers only the washing. */
  FINISH_PIECE(shift_lead, stain_expert, ironer, washer, owner),
  /** The washing, for a washer who wants a screen. Not the dry cleaning. */
  WASH(washer, owner),
  /** The own ironing. */
  IRON(ironer, owner),
  /** The final check, and the parcels that leave. */
  PACK(packer, shift_lead, owner),

  /** Where every piece is. */
  SEE_PLACES(shift_lead, operations_admin, owner),
  /** What all ironers have done. The money only for those who may see the pay. */
  SEE_IRONING(shift_lead, packer, accounts_admin, owner),
  SEE_PAY(accounts_admin, owner),
  IRONING_RATES(owner),

  /** Pieces for each day, days for each service, and when the shop is closed. */
  LIMITS(shift_lead, owner),

  SEE_ALL_ORDERS(operations_admin, accounts_admin, owner),
  /** Confirm orders, give out work, see where everybody is. */
  PLAN_WORK(operations_admin, owner),
  /** Where every delivery man was on a working day, and how long he stood there. */
  SEE_WAYS(owner),
  /** Where the shop goes to and when, and who goes there. */
  AREAS(operations_admin, owner),
  CUSTOMERS(operations_admin, owner),
  /** Open an account for somebody who calls, and book for them. */
  BOOK_FOR_CALLER(operations_admin, owner),
  /** Read the reports and propose an answer. */
  CLAIMS(operations_admin, owner),
  /** Everything that goes wrong today, with a name beside it. */
  PROBLEMS(operations_admin, owner),
  /** Say what the shop pays for a piece, and if something is cut from a pay. */
  DECIDE(owner),
  /** Only roles of the shop and the delivery: everything else needs {@link #ADMIN_ACCOUNTS} as well. */
  STAFF_ACCOUNTS(operations_admin, owner),
  /** Say what a role may do, and make somebody an admin. Always the owner: it cannot be ticked. */
  ADMIN_ACCOUNTS(owner),
  /** Who changed an account, when and why, and where the person was signed in. */
  ACCOUNT_HISTORY(owner),
  /** Search everything that anybody changed. Accounts and roles only with {@link #ACCOUNT_HISTORY}. */
  HISTORY(accounts_admin, owner),
  /** Prices, cloth types and the delivery charge. Phone numbers and limits for money need {@link #SHOP_NUMBERS}. */
  PRICES(accounts_admin, owner),
  /** Whether the delivery is free, the phone and bKash numbers, and the limits for money, see SettingsService. */
  SHOP_NUMBERS(owner),
  /** The name and the look of the shop, the texts of the website, the policies, the messages to customers and the lists. */
  SHOP_FACE(owner),
  CHECK_PAYMENTS(accounts_admin, owner),
  REFUNDS(accounts_admin, owner),
  /** Something off the next order, up to the limit for an order. */
  CREDITS(operations_admin, accounts_admin, owner),
  /** Credits above the limit, and taking back what somebody else has given. */
  ALL_CREDITS(accounts_admin, owner),
  /** Count envelopes, give change, close a day. */
  CASH(accounts_admin, owner),
  /** Take missing cash off the name of a delivery man. */
  FORGIVE_SHORTAGE(owner),
  /** Write down money that goes out, also wages. */
  EXPENSES(accounts_admin, owner),
  /** Taken in, spent, and where every taka is. */
  SEE_MONEY(accounts_admin, owner),
  /** Ask the owner if a customer may pay later. Delivery men for their own stops. */
  ASK_PAY_LATER(delivery_man, operations_admin, owner),
  /** Let a customer take the parcel and pay later. */
  PAY_LATER(owner),
  COUPONS(owner),
  REPORTS(operations_admin, accounts_admin, owner),
  /** Messages to everybody, and what the landing page shows. */
  NEWS(operations_admin, accounts_admin, owner);

  private final Set<UserRole> roles;

  Right(UserRole... roles) {
    this.roles = Set.of(roles);
  }

  /** Whether a role has it, as long as the owner has not ticked something else. */
  public boolean isStandardFor(UserRole role) {
    return this == OPEN || roles.contains(role);
  }

  public static Set<Right> standardOf(UserRole role) {
    var rights = EnumSet.noneOf(Right.class);
    Arrays.stream(values()).filter(right -> right != OPEN && right.isStandardFor(role)).forEach(rights::add);
    return rights;
  }
}
