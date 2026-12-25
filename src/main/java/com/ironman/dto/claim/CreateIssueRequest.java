package com.ironman.dto.claim;

import com.ironman.model.IssueType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * @param itemId        the line of the order. Needed when it is about one piece
 * @param customerPrice what the customer paid for the piece once
 * @param ageMonths     how old it is
 */
public record CreateIssueRequest(@NotNull IssueType type, @NotBlank @Size(max = 1000) String description, UUID itemId,
                                 @DecimalMin("1") @Digits(integer = 8, fraction = 2) BigDecimal customerPrice, @Min(0) @Max(1200) Integer ageMonths) {}
