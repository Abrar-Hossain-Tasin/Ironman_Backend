package com.ironman.dto.money;

import com.ironman.config.SaysWhy;
import com.ironman.config.WholeTaka;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CreditRequest(@NotNull @DecimalMin("1") @WholeTaka @Digits(integer = 6, fraction = 2) BigDecimal amount, @SaysWhy @Size(max = 300) String reason) {}
