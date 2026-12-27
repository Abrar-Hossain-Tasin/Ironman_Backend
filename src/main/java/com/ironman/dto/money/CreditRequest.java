package com.ironman.dto.money;

import com.ironman.config.WholeTaka;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CreditRequest(@NotNull @DecimalMin("1") @WholeTaka @Digits(integer = 6, fraction = 2) BigDecimal amount, @NotBlank @Size(max = 300) String reason) {}
