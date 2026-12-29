package com.ironman.dto.location;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * @param accuracy in metres, if the phone knows it
 * @param fake     another app on the phone makes this place up. Empty: no
 */
public record PlaceRequest(
    @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
    @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude,
    BigDecimal accuracy,
    Boolean fake
) {
  public boolean isFake() {
    return Boolean.TRUE.equals(fake);
  }
}
