package com.ironman.dto.payment;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** @param amount the right one, which takes the place of the wrong one. Empty: this payment never came */
public record StrikePaymentRequest(@NotBlank @Size(max = 300) String reason, @Positive @Digits(integer = 8, fraction = 2) BigDecimal amount) {}
