package com.ironman.dto.claim;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * The owner writes down what happened, and the person answers.
 *
 * @param issueId    the claim, or
 * @param envelopeId the envelope in which money was missing
 * @param loss       what the shop has lost. A cut is never more
 */
public record PayCutRequest(@NotNull UUID workerId, UUID issueId, UUID envelopeId, @NotNull @DecimalMin("1") @Digits(integer = 8, fraction = 2) BigDecimal loss,
                            @NotBlank @Size(max = 1000) String record) {}
