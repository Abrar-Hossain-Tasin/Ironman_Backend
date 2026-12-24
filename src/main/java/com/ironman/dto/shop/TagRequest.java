package com.ironman.dto.shop;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Another tag, because the one that was meant is lost or broken. */
public record TagRequest(@Min(1) @Max(99_999) int number) {}
