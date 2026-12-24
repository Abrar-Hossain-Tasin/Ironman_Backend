package com.ironman.dto.pricing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WindowRequest(@Min(1) @Max(1000) int visits, boolean offered, @NotBlank @Size(max = 500) String reason) {}
