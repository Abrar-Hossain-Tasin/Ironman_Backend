package com.ironman.dto.pricing;

import com.ironman.model.ShopSettings;
import java.math.BigDecimal;

/** What everybody may know about the shop: what the delivery costs, and how to reach and to pay us. */
public record ShopNumbersResponse(
    BigDecimal deliveryCharge,
    BigDecimal freeDeliveryFrom,
    BigDecimal extraTripCharge,
    int lossFactor,
    String bkashNumber,
    String shopPhone
) {
  public static ShopNumbersResponse from(ShopSettings numbers) {
    return new ShopNumbersResponse(numbers.getDeliveryCharge(), numbers.getFreeDeliveryFrom(), numbers.getExtraTripCharge(), numbers.getLossFactor(),
        numbers.getBkashNumber(), numbers.getShopPhone());
  }
}
