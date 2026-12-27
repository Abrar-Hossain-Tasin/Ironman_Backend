package com.ironman.dto.pricing;

import com.ironman.config.WholeTaka;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.UUID;

/** A new price counts from now on. Orders that were booked before keep theirs. */
public record PricingUpdateRequest(
    @NotNull UUID serviceCategoryId,
    @NotNull UUID clothingTypeId,
    @NotNull @Positive @WholeTaka @Digits(integer = 6, fraction = 2) BigDecimal price,
    @NotBlank String reason
) {}
