package com.ironman.dto.pricing;

import com.ironman.model.DiscountType;
import com.ironman.model.ShopSettings;
import java.math.BigDecimal;

/** What clothes cost on top that come back on the day of the pickup: percent of the work, or taka for the order. */
public record SameDayPrice(DiscountType type, BigDecimal value) {
  public static SameDayPrice from(ShopSettings numbers) {
    return new SameDayPrice(numbers.getSameDayType(), numbers.getSameDayValue());
  }
}
