package com.ironman.dto.claim;

import com.ironman.model.ClaimSolution;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * The proposal of the operations admin, or the decision of the owner.
 *
 * @param amount only with money, and never above the limit. The price of the work comes on top
 * @param answer what the customer reads
 */
public record SolutionRequest(@NotNull ClaimSolution solution, @DecimalMin("1") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                              @NotBlank @Size(max = 1000) String answer) {}
