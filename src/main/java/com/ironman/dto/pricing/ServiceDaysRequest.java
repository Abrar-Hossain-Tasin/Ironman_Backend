package com.ironman.dto.pricing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ServiceDaysRequest(@Min(1) @Max(30) int days, @NotBlank @Size(max = 500) String reason) {}
