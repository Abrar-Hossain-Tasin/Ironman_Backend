package com.ironman.dto.payment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The customer sends only the number. How much it has to be is what the order says. */
public record BkashRequest(
    @NotBlank @Pattern(regexp = NUMBER, message = WRONG_NUMBER) String transactionId,
    @Size(max = 20) String payerPhone
) {
  public static final String NUMBER = "\\s*[A-Za-z0-9]{6,20}\\s*";
  public static final String WRONG_NUMBER = "The transaction number stands in the message of bKash. It has 6 to 20 letters and digits.";
}
