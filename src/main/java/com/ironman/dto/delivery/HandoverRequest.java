package com.ironman.dto.delivery;

import com.ironman.dto.payment.BkashRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * The parcel is handed over, and the money is taken.
 *
 * @param due           what stood on the screen
 * @param cash          empty: nothing in cash
 * @param bkash         empty: nothing with bKash. Else it needs its number
 * @param receivedBy    who took the parcel and paid
 */
public record HandoverRequest(
    @NotNull @Valid Tap tap,
    @NotNull BigDecimal due,
    @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal cash,
    @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal bkash,
    @Pattern(regexp = BkashRequest.NUMBER, message = BkashRequest.WRONG_NUMBER) String transactionId,
    @NotBlank @Size(max = 120) String receivedBy,
    @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
    @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude
) {}
