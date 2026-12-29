package com.ironman.dto.location;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/** Where he was while the phone had no internet. */
public record LaterPlacesRequest(@NotEmpty @Size(max = 500) List<@NotNull @Valid Place> places) {
  /** @param secondsAgo and not a time, because the clock of a phone can be set */
  public record Place(
      @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
      @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude,
      BigDecimal accuracy,
      @Min(0) @Max(86_400) int secondsAgo
  ) {}
}
