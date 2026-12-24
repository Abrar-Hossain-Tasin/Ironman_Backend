package com.ironman.dto.payment;

import com.ironman.model.PaidWith;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Money that came straight into the shop, or a bKash number that the customer said on the phone. */
public record OfficePaymentRequest(
    @NotNull PaidWith method,
    @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal amount,
    @NotBlank @Size(max = 120) String paidBy,
    @Pattern(regexp = BkashRequest.NUMBER, message = BkashRequest.WRONG_NUMBER) String transactionId,
    @Size(max = 300) String note
) {}
