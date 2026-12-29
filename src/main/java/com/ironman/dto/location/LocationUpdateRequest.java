package com.ironman.dto.location;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.UUID;

/** @param orderId the one that he is on the way to. Empty: to nobody, and the shop follows him during the working hours */
public record LocationUpdateRequest(
        @NotNull @DecimalMin("-90.0")  @DecimalMax("90.0")  BigDecimal latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude,
        BigDecimal accuracy,   // optional, metres
        UUID orderId
) {
    public PlaceRequest place() {
        return new PlaceRequest(latitude, longitude, accuracy, null);
    }
}
