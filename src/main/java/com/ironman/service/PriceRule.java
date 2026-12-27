package com.ironman.service;

import com.ironman.model.Coupon;
import com.ironman.model.DiscountType;
import com.ironman.model.LaundryOrder;
import com.ironman.model.ShopSettings;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Makes every total: at booking and at the door. The website has the same rule in lib/price-rule.ts,
 * because a delivery man must see the new total without internet. Both are tested with the same file
 * of examples, price-examples.json.
 */
public final class PriceRule {
  private PriceRule() {}

  /** So many pieces for this price each. */
  public record Line(int quantity, BigDecimal unitPrice) {}

  /**
   * @param services what the work costs. Delivery is free from a certain amount of work, before any discount
   * @param sameDay  the extra price, because the clothes come back on the day of the pickup
   */
  public record Bill(BigDecimal services, BigDecimal delivery, BigDecimal extraTrips, BigDecimal sameDay, BigDecimal discount, BigDecimal credit,
                     BigDecimal total) {

    public void writeInto(LaundryOrder order) {
      order.setServicesTotal(services);
      order.setDeliveryCharge(delivery);
      order.setExtraTripCharge(extraTrips);
      order.setSameDayCharge(sameDay);
      order.setDiscountAmount(discount);
      order.setCreditAmount(credit);
      order.setTotalAmount(total);
      order.spreadCredits();
    }
  }

  public static BigDecimal services(List<Line> lines) {
    return lines.stream().map(line -> line.unitPrice().multiply(BigDecimal.valueOf(line.quantity())))
        .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
  }

  public static BigDecimal delivery(BigDecimal services, ShopSettings numbers) {
    return services.compareTo(numbers.getFreeDeliveryFrom()) < 0 ? numbers.deliveryChargeNow() : BigDecimal.ZERO;
  }

  /** What this much work costs on top on the same day, rounded up to a whole taka. Work that was not done costs nothing on top. */
  public static BigDecimal sameDay(BigDecimal services, ShopSettings numbers) {
    BigDecimal value = numbers.getSameDayValue();
    BigDecimal extra = services.signum() == 0 ? BigDecimal.ZERO
        : numbers.getSameDayType() == DiscountType.fixed ? value : services.multiply(value).movePointLeft(2);
    return extra.setScale(0, RoundingMode.CEILING).setScale(2);
  }

  /** What a coupon takes off this much work, rounded up to a whole taka, because nobody pays half a taka. Nothing below the coupon's smallest order. */
  public static BigDecimal discount(BigDecimal services, Coupon coupon) {
    if (services.compareTo(coupon.getMinOrderAmount()) < 0) {
      return BigDecimal.ZERO;
    }
    BigDecimal value = coupon.getDiscountValue();
    BigDecimal most = coupon.getMaxDiscountAmount();
    BigDecimal discount = coupon.getDiscountType() == DiscountType.fixed ? value : services.multiply(value).movePointLeft(2);
    discount = discount.setScale(0, RoundingMode.CEILING);
    if (coupon.getDiscountType() == DiscountType.percent && most != null) {
      discount = discount.min(most);
    }
    return discount.min(services).setScale(2, RoundingMode.HALF_UP);
  }

  /** The shop does less than it promised. Nothing gets dearer by that: the discount and the free delivery stay. */
  public static Bill less(LaundryOrder order, BigDecimal services) {
    BigDecimal delivery = services.signum() == 0 ? BigDecimal.ZERO // nothing was done at all
        : order.getDeliveryCharge().min(delivery(services, order.getSettings()));
    BigDecimal sameDay = order.paysForSameDay() ? order.getSameDayCharge().min(sameDay(services, order.getSettings())) : BigDecimal.ZERO;
    return bill(services, delivery, order.getExtraTripCharge(), sameDay, order.getDiscountAmount(), order.getCreditAmount());
  }

  /** The same order with this much work and this discount. Its trips, its credits and its promise stay as they are. */
  public static Bill bill(LaundryOrder order, BigDecimal services, BigDecimal discount) {
    return bill(services, order.getSettings(), order.paysForSameDay(), order.getExtraTripCharge(), discount, order.creditsTogether());
  }

  /** @param sameDay the clothes come back on the day of the pickup */
  public static Bill bill(BigDecimal services, ShopSettings numbers, boolean sameDay, BigDecimal extraTrips, BigDecimal discount, BigDecimal credit) {
    return bill(services, delivery(services, numbers), extraTrips, sameDay ? sameDay(services, numbers) : BigDecimal.ZERO, discount, credit);
  }

  /** A discount is never above the work, and a credit never above the bill. */
  private static Bill bill(BigDecimal services, BigDecimal delivery, BigDecimal extraTrips, BigDecimal sameDay, BigDecimal discount, BigDecimal credit) {
    BigDecimal less = discount.min(services);
    BigDecimal cost = services.add(delivery).add(extraTrips).add(sameDay).subtract(less);
    BigDecimal used = credit.min(cost);
    return new Bill(services, delivery, extraTrips, sameDay, less, used, cost.subtract(used));
  }
}
