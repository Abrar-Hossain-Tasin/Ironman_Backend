package com.ironman.dto.money;

import com.ironman.model.MoneyPlace;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Money from one place of the shop to another, for example to the bank. */
public record TransferRequest(@NotNull MoneyPlace from, @NotNull MoneyPlace to, @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                              @NotBlank @Size(max = 300) String reason) {}
