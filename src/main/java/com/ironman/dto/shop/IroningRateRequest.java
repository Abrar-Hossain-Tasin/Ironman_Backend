package com.ironman.dto.shop;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** @param from the beginning of this day. Empty: from now on */
public record IroningRateRequest(@NotNull @DecimalMin("0.5") @DecimalMax("10000") @Digits(integer = 5, fraction = 2) BigDecimal rate, LocalDate from,
                                 @SaysWhy @Size(max = 300) String reason) {}
