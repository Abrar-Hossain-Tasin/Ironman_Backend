package com.ironman.dto.money;

import com.ironman.config.ShopTime;
import com.ironman.model.Credit;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Taken off the next order.
 *
 * @param state   "open", "used", "ended" or "struck_out"
 * @param usedOn  the number of that order
 * @param givenBy only for the office, like who has struck it out
 */
public record CreditResponse(UUID id, String customer, BigDecimal amount, String reason, LocalDate expiresOn, String state, UUID fromOrderId, String fromOrder, String usedOn,
                             BigDecimal usedAmount, String givenBy, Instant givenAt, String struck, Instant struckAt, String struckBy) {

  public static CreditResponse from(Credit one, boolean forOffice) {
    return new CreditResponse(one.getId(), one.getCustomer().getFullName(), one.getAmount(), one.getReason(), one.getExpiresOn(), stateOf(one),
        one.getFromOrder() == null ? null : one.getFromOrder().getId(), one.getFromOrder() == null ? null : one.getFromOrder().getOrderNumber(),
        one.getUsedOn() == null ? null : one.getUsedOn().getOrderNumber(), one.getUsedAmount(), forOffice ? one.getGivenBy().getFullName() : null, one.getGivenAt(),
        one.getStruckReason(), one.getStruckAt(), forOffice && one.getStruckBy() != null ? one.getStruckBy().getFullName() : null);
  }

  private static String stateOf(Credit one) {
    return one.getStruckAt() != null ? "struck_out" : one.getUsedOn() != null ? "used" : one.getExpiresOn().isBefore(ShopTime.today()) ? "ended" : "open";
  }
}
