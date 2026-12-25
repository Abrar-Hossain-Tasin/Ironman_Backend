package com.ironman.dto.claim;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** What the customer paid for the piece once, and how old it is. */
public record WorthRequest(@NotNull @DecimalMin("1") @Digits(integer = 8, fraction = 2) BigDecimal customerPrice, @NotNull @Min(0) @Max(1200) Integer ageMonths) {}
