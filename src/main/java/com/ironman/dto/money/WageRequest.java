package com.ironman.dto.money;

import com.ironman.model.MoneyPlace;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Pay for these days. A part of it is possible too, and then the rest for the same days. */
public record WageRequest(@NotNull UUID personId, @NotNull LocalDate from, @NotNull LocalDate until,
                          @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount, @NotNull MoneyPlace paidFrom, @Size(max = 300) String note) {}
