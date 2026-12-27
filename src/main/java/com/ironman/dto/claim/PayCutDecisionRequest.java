package com.ironman.dto.claim;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** @param amount 0: nothing is cut */
public record PayCutDecisionRequest(@NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal amount, @SaysWhy @Size(max = 1000) String text) {}
