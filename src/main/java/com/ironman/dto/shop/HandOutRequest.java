package com.ironman.dto.shop;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** @param due the amount that both of them have read on the screen */
public record HandOutRequest(@NotNull BigDecimal due, @Min(1) @Max(20) int bagCount) {}
