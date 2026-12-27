package com.ironman.dto.pricing;

import com.ironman.model.PhoneOrderCopy;
import com.ironman.model.BkashKind;
import com.ironman.model.DiscountType;
import com.ironman.model.ShopSettings;
import java.math.BigDecimal;
import java.util.List;

/** All numbers of the shop as they are today, and what was changed. Orders keep the numbers they were booked with. */
public record NumbersResponse(boolean deliveryChargeOn, BigDecimal deliveryCharge, BigDecimal freeDeliveryFrom, BigDecimal extraTripCharge,
                              boolean sameDayOn, DiscountType sameDayType, BigDecimal sameDayValue, BigDecimal changeAmount, BigDecimal creditLimit,
                              int creditDays, int lossFactor, int claimHours, int answerHours, int searchHours, int doorWaitMinutes, int refundDays, String bkashNumber, BkashKind bkashKind, String shopPhone, String shopEmail, PhoneOrderCopy phoneOrderCopy, boolean payCutsAllowed,
                              List<ChangeResponse> changes) {
  public static NumbersResponse from(ShopSettings now, List<ChangeResponse> changes) {
    return new NumbersResponse(now.isDeliveryChargeOn(), now.getDeliveryCharge(), now.getFreeDeliveryFrom(), now.getExtraTripCharge(),
        now.isSameDayOn(), now.getSameDayType(), now.getSameDayValue(), now.getChangeAmount(), now.getCreditLimit(),
        now.getCreditDays(), now.getLossFactor(), now.getClaimHours(), now.getAnswerHours(), now.getSearchHours(), now.getDoorWaitMinutes(), now.getRefundDays(), now.getBkashNumber(), now.getBkashKind(), now.getShopPhone(), now.getShopEmail(), now.getPhoneOrderCopy(), now.isPayCutsAllowed(), changes);
  }
}
