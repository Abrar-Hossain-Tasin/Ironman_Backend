package com.ironman.dto.money;

import com.ironman.model.HandedTo;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * The envelope after the shift.
 *
 * @param expected what the page said. If the list has changed meanwhile, it is shown again first
 * @param amount   what is in it and stands on it
 * @param waiting  steps that wait on the phone, so their cash is not in the list yet
 */
public record EnvelopeRequest(
    @NotNull BigDecimal expected,
    @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
    @NotNull HandedTo handedTo,
    @Size(max = 300) String note,
    @Min(0) int waiting
) {}
