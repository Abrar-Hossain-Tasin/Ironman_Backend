package com.ironman.dto.pricing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param weeklyDayOff  0 is Sunday. Empty: open every day
 * @param sameDayPieces so many can come back on the day of their pickup. Empty: as before
 */
public record UsualLimitRequest(@Min(1) @Max(100000) int limit, @Min(0) @Max(6) Integer weeklyDayOff, @Min(0) @Max(100000) Integer sameDayPieces,
                                @NotBlank @Size(max = 500) String reason) {}
