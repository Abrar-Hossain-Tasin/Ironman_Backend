package com.ironman.dto.payment;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

/** @param amount what bKash shows. Empty: the amount of the entry */
public record FoundRequest(@Positive @Digits(integer = 8, fraction = 2) BigDecimal amount) {}
