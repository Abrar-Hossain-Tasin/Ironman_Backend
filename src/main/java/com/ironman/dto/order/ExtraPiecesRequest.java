package com.ironman.dto.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * What the customer said in the call.
 *
 * @param doThem     no: they come back as they are and cost nothing
 * @param agreedName who said it
 * @param total      what the office told the customer
 */
public record ExtraPiecesRequest(@NotNull Boolean doThem, @NotBlank @Size(max = 120) String agreedName, @NotNull BigDecimal total) {}
