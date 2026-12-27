package com.ironman.dto.money;

import com.ironman.dto.payment.BkashRequest;
import com.ironman.config.SaysWhy;
import com.ironman.model.PaidWith;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Money that was just given back.
 *
 * @param transactionId the number of bKash, or
 * @param signedBy      who signed for the cash
 */
public record RefundRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount, @NotNull PaidWith method,
                            @Pattern(regexp = BkashRequest.NUMBER, message = BkashRequest.WRONG_NUMBER) String transactionId, @Size(max = 120) String signedBy,
                            @SaysWhy @Size(max = 500) String reason) {}
