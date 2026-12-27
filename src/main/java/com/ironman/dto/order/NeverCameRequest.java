package com.ironman.dto.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * The customer agrees that there were fewer pieces than the delivery man has written down.
 *
 * @param agreedName who said it
 * @param total      what the office told the customer
 */
public record NeverCameRequest(@NotBlank @Size(max = 120) String agreedName, @NotNull BigDecimal total) {}
