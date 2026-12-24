package com.ironman.dto.money;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** What was counted. Nothing at all is possible too. */
public record AmountRequest(@NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal amount) {}
