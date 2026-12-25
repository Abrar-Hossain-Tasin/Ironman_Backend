package com.ironman.dto.pricing;

import com.ironman.model.BkashKind;
import com.ironman.model.ShopSettings;
import java.math.BigDecimal;
import java.util.List;

/** All numbers of the shop as they are today, and what was changed. Orders keep the numbers they were booked with. */
public record NumbersResponse(BigDecimal deliveryCharge, BigDecimal freeDeliveryFrom, BigDecimal extraTripCharge, BigDecimal changeAmount, BigDecimal creditLimit,
                              int creditDays, int lossFactor, String bkashNumber, BkashKind bkashKind, String shopPhone, String shopEmail, boolean payCutsAllowed,
                              List<ChangeResponse> changes) {
  public static NumbersResponse from(ShopSettings now, List<ChangeResponse> changes) {
    return new NumbersResponse(now.getDeliveryCharge(), now.getFreeDeliveryFrom(), now.getExtraTripCharge(), now.getChangeAmount(), now.getCreditLimit(),
        now.getCreditDays(), now.getLossFactor(), now.getBkashNumber(), now.getBkashKind(), now.getShopPhone(), now.getShopEmail(), now.isPayCutsAllowed(), changes);
  }
}
