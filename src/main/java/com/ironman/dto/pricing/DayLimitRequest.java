package com.ironman.dto.pricing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param note what customers read about a closed day, for example "Eid" */
public record DayLimitRequest(boolean open, @Min(0) @Max(100000) int limit, @Size(max = 60) String note, @NotBlank @Size(max = 500) String reason) {}
