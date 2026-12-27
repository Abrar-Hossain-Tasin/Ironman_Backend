package com.ironman.dto.pricing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param sameDayHours so many hours after the pickup it can come back on the same day. 0: never. Empty: as before */
public record ServiceDaysRequest(@Min(1) @Max(30) int days, @Min(0) @Max(8) Integer sameDayHours, @NotBlank @Size(max = 500) String reason) {}
