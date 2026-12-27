package com.ironman.dto.payment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The customer sends only the number. How much it has to be is what the order says. */
public record BkashRequest(
    @NotBlank @Pattern(regexp = NUMBER, message = WRONG_NUMBER) String transactionId,
    @Size(max = 20) String payerPhone
) {
  /** Like 9KJ7H3B2QA. A word is never one. */
  public static final String NUMBER = "\\s*(?=[A-Za-z]*[0-9])[A-Za-z0-9]{10}\\s*";
  public static final String WRONG_NUMBER = "This is not a transaction number of bKash. It stands behind TrxID in the message of bKash and has exactly 10 English letters and digits, like 9KJ7H3B2QA.";
}
