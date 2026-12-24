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

  /** @param services what the work costs. Delivery is free from a certain amount of work, before any discount */
  public record Bill(BigDecimal services, BigDecimal delivery, BigDecimal extraTrips, BigDecimal discount, BigDecimal credit,
                     BigDecimal total) {

    public void writeInto(LaundryOrder order) {
      order.setServicesTotal(services);
      order.setDeliveryCharge(delivery);
      order.setExtraTripCharge(extraTrips);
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

  public static BigDecimal delivery(BigDecimal services, BigDecimal charge, BigDecimal freeFrom) {
    return services.compareTo(freeFrom) < 0 ? charge : BigDecimal.ZERO;
  }

  /** What a coupon takes off this much work. Nothing below the coupon's smallest order. */
  public static BigDecimal discount(BigDecimal services, Coupon coupon) {
    if (services.compareTo(coupon.getMinOrderAmount()) < 0) {
      return BigDecimal.ZERO;
    }
    BigDecimal value = coupon.getDiscountValue();
    BigDecimal most = coupon.getMaxDiscountAmount();
    BigDecimal discount = coupon.getDiscountType() == DiscountType.fixed ? value : services.multiply(value).movePointLeft(2);
    if (coupon.getDiscountType() == DiscountType.percent && most != null) {
      discount = discount.min(most);
    }
    return discount.min(services).setScale(2, RoundingMode.HALF_UP);
  }

  /** The shop does less than it promised. Nothing gets dearer by that: the discount and the free delivery stay. */
  public static Bill less(LaundryOrder order, BigDecimal services) {
    BigDecimal delivery = services.signum() == 0 ? BigDecimal.ZERO // nothing was done at all
        : order.getDeliveryCharge().min(delivery(services, order.getSettings().getDeliveryCharge(), order.getSettings().getFreeDeliveryFrom()));
    BigDecimal cost = services.add(delivery).add(order.getExtraTripCharge());
    BigDecimal less = order.getDiscountAmount().min(services);
    BigDecimal used = order.getCreditAmount().min(cost.subtract(less));
    return new Bill(services, delivery, order.getExtraTripCharge(), less, used, cost.subtract(less).subtract(used));
  }

  /** A discount or a credit is never above the bill. */
  public static Bill bill(BigDecimal services, ShopSettings numbers, BigDecimal extraTrips, BigDecimal discount, BigDecimal credit) {
    BigDecimal delivery = delivery(services, numbers.getDeliveryCharge(), numbers.getFreeDeliveryFrom());
    BigDecimal cost = services.add(delivery).add(extraTrips);
    BigDecimal less = discount.min(services);
    BigDecimal used = credit.min(cost.subtract(less));
    return new Bill(services, delivery, extraTrips, less, used, cost.subtract(less).subtract(used));
  }
}
