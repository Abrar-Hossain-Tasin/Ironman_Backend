package com.ironman.dto.money;

import com.ironman.model.ExpenseKind;
import com.ironman.model.MoneyPlace;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Money that goes out.
 *
 * @param takenById   one of the staff, or
 * @param takenByName somebody else
 */
public record ExpenseRequest(@NotNull ExpenseKind kind, @NotBlank @Size(max = 300) String description,
                             @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount, @NotNull MoneyPlace paidFrom,
                             UUID takenById, @Size(max = 120) String takenByName) {}
