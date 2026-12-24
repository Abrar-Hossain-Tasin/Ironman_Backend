package com.ironman.dto.delivery;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;

/** The two calls by the clock of the phone, and where the delivery man stands. The place is empty if the phone does not tell it. */
public record NobodyHomeRequest(
    @NotNull @Valid Tap tap,
    Instant firstCallAt,
    Instant secondCallAt,
    @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
    @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude
) {}
