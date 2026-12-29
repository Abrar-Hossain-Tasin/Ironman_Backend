package com.ironman.dto.pricing;

import com.ironman.model.BkashKind;
import com.ironman.model.ShopSettings;
import java.math.BigDecimal;

/**
 * What everybody may know about the shop: what the delivery costs, and how to reach and to pay us.
 *
 * @param deliveryCharge 0, while pickup and return are free
 * @param sameDay        what it costs on top to get the clothes back on the day of the pickup. Empty: not offered
 * @param customersSeeDeliveryMan whether an order has a map while he comes to the door
 * @param website        its address, for the office people who open the app: their pages are only there
 */
public record ShopNumbersResponse(
    BigDecimal deliveryCharge,
    BigDecimal freeDeliveryFrom,
    BigDecimal extraTripCharge,
    SameDayPrice sameDay,
    int lossFactor,
    String bkashNumber,
    BkashKind bkashKind,
    String shopPhone,
    String shopEmail,
    int claimHours,
    int answerHours,
    int searchHours,
    int doorWaitMinutes,
    int refundDays,
    boolean customersSeeDeliveryMan,
    String website
) {
  public static ShopNumbersResponse from(ShopSettings numbers, String website) {
    return new ShopNumbersResponse(numbers.deliveryChargeNow(), numbers.getFreeDeliveryFrom(), numbers.getExtraTripCharge(),
        numbers.isSameDayOn() ? SameDayPrice.from(numbers) : null, numbers.getLossFactor(),
        numbers.getBkashNumber(), numbers.getBkashKind(), numbers.getShopPhone(), numbers.getShopEmail(), numbers.getClaimHours(), numbers.getAnswerHours(),
        numbers.getSearchHours(), numbers.getDoorWaitMinutes(), numbers.getRefundDays(), numbers.isCustomersSeeDeliveryMan(), website);
  }
}
