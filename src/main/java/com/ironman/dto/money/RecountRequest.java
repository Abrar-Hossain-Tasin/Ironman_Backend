package com.ironman.dto.money;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** The right number for an envelope that was counted wrong. */
public record RecountRequest(@NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal amount, @NotBlank @Size(max = 500) String reason) {}
