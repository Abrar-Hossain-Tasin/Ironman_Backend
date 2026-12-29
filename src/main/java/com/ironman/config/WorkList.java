package com.ironman.config;

import static com.ironman.config.Right.*;

import com.ironman.model.UserRole;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The work that the owner can tick for a role or for one person, in the order of the page. One tick can bring small rights
 * along that nobody would think of: who irons also has to open the page of the shop.
 *
 * <p>A right that is not here cannot be ticked: it comes along with another one, or it belongs to every customer, to
 * everybody who works here, or only to the owner. WorkListTest says if a new one is forgotten.
 */
public final class WorkList {
  public enum Area { delivery, shop, orders, customers, offers, money, team }

  /** @param brings also what those bring in turn */
  public record Work(Right right, Area area, Set<Right> brings) {
    /** Orders, customers, money and accounts. The operations admin gives out only what happens in the shop and at the door. */
    public boolean isOnlyFromTheOwner() {
      return area != Area.delivery && area != Area.shop;
    }
  }

  private static final Map<Right, Work> LIST = new LinkedHashMap<>();

  static {
    add(Area.delivery, DELIVER, SEE_PARCEL, SEE_ADDRESS, SEE_PHOTO, ASK_PAY_LATER);

    add(Area.shop, LEAD_SHOP, SHOP_WORK, FINISH_PIECE, SEE_PHOTO);
    add(Area.shop, WASH, SHOP_WORK, FINISH_PIECE, SEE_PHOTO);
    add(Area.shop, CONDITION, SHOP_WORK, FINISH_PIECE, SEE_PHOTO);
    add(Area.shop, IRON, SHOP_WORK, FINISH_PIECE, SEE_PHOTO);
    add(Area.shop, PACK, SHOP_WORK, SEE_PHOTO);
    add(Area.shop, LIMITS, SHOP_WORK, SEE_PHOTO);
    add(Area.shop, SEE_PLACES, SEE_PHOTO);
    add(Area.shop, SEE_IRONING, SEE_PHOTO);

    add(Area.orders, SEE_ALL_ORDERS, SEE_ORDER, SEE_PARCEL, SEE_PHOTO);
    add(Area.orders, PROBLEMS, SEE_ALL_ORDERS);
    add(Area.orders, PLAN_WORK, SEE_ALL_ORDERS, SEE_ADDRESS, FOLLOW_DELIVERY);
    add(Area.orders, CHANGE_ORDER, SEE_ALL_ORDERS, SEE_ADDRESS, ASK_PRICE, REPORT, ANSWER_QUESTION, ASK_PAY_LATER);
    add(Area.orders, AREAS);

    add(Area.customers, CUSTOMERS, SEE_ALL_ORDERS, SEE_ADDRESS);
    add(Area.customers, BOOK_FOR_CALLER, CUSTOMERS, ASK_PRICE);
    add(Area.customers, CLAIMS, SEE_ALL_ORDERS);
    add(Area.customers, CREDITS, SEE_ALL_ORDERS);
    add(Area.customers, ALL_CREDITS, CREDITS);
    add(Area.customers, PAY_LATER, SEE_ALL_ORDERS);
    add(Area.customers, DECIDE, CLAIMS);

    add(Area.offers, NEWS);
    add(Area.offers, COUPONS);
    add(Area.offers, PRICES);
    add(Area.offers, SHOP_NUMBERS, PRICES);
    add(Area.offers, SHOP_FACE);

    add(Area.money, SEE_MONEY);
    add(Area.money, REPORTS);
    add(Area.money, CHECK_PAYMENTS, SEE_ALL_ORDERS);
    add(Area.money, CASH);
    add(Area.money, EXPENSES);
    add(Area.money, REFUNDS, SEE_ALL_ORDERS);
    add(Area.money, SEE_PAY, SEE_IRONING);
    add(Area.money, IRONING_RATES, SEE_PAY);
    add(Area.money, FORGIVE_SHORTAGE, CASH);

    add(Area.team, STAFF_ACCOUNTS);
    add(Area.team, SEE_WAYS);
    add(Area.team, HISTORY);
    add(Area.team, ACCOUNT_HISTORY, HISTORY);
  }

  private WorkList() {}

  /** What it brings has to stand above it, so that everything comes along. */
  private static void add(Area area, Right right, Right... brings) {
    var all = EnumSet.noneOf(Right.class);
    Arrays.stream(brings).forEach(one -> {
      all.add(one);
      if (LIST.containsKey(one)) {
        all.addAll(LIST.get(one).brings());
      }
    });
    LIST.put(right, new Work(right, area, all));
  }

  public static Collection<Work> all() {
    return LIST.values();
  }

  /** Only what can be ticked. */
  public static Set<Right> known(Collection<Right> rights) {
    return rights.stream().filter(LIST::containsKey).collect(Collectors.toCollection(() -> EnumSet.noneOf(Right.class)));
  }

  /** What is ticked for a role as long as the owner has changed nothing. */
  public static Set<Right> standardOf(UserRole role) {
    return known(Right.standardOf(role));
  }

  public static Set<Right> withWhatItBrings(Collection<Right> ticked) {
    var rights = known(ticked);
    known(ticked).forEach(right -> rights.addAll(LIST.get(right).brings()));
    return rights;
  }

  public static boolean isOnlyFromTheOwner(Collection<Right> ticked) {
    return known(ticked).stream().anyMatch(right -> LIST.get(right).isOnlyFromTheOwner());
  }

  /** In the order of the page. */
  public static List<Right> sorted(Collection<Right> ticked) {
    return LIST.keySet().stream().filter(ticked::contains).toList();
  }
}
