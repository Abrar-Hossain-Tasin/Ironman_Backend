package com.ironman.dto.pricing;

import com.ironman.model.ServicePricing;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A price of today or of the past, for the accounts admin and the owner.
 *
 * @param effectiveTo empty: this is the price of today
 * @param setBy the name of the person, empty for the first price list
 */
public record PriceHistoryResponse(
    UUID id,
    String serviceCategoryName,
    String clothingTypeName,
    BigDecimal price,
    Instant effectiveFrom,
    Instant effectiveTo,
    String setBy,
    String reason
) {
  public static PriceHistoryResponse from(ServicePricing pricing) {
    return new PriceHistoryResponse(
        pricing.getId(),
        pricing.getServiceCategory().getName(),
        pricing.getClothingType().getName(),
        pricing.getPrice(),
        pricing.getEffectiveFrom(),
        pricing.getEffectiveTo(),
        pricing.getSetByAdmin() == null ? null : pricing.getSetByAdmin().getFullName(),
        pricing.getReason()
    );
  }
}
