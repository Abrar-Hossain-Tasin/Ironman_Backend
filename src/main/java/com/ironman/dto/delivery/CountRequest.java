package com.ironman.dto.delivery;

import com.ironman.dto.order.OrderItemRequest;
import com.ironman.model.AgreedHow;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * What was counted at the door, and who said yes to it.
 *
 * @param lines      every booked line, also one with nothing
 * @param more       pieces that were not booked, at the price of today
 * @param total      what stood on the screen or on the slip at the yes
 * @param agreedName the customer, or the person whom the customer named
 */
public record CountRequest(
    @NotNull @Valid Tap tap,
    @NotEmpty List<@Valid Line> lines,
    List<@Valid OrderItemRequest> more,
    @NotNull BigDecimal total,
    @NotBlank @Size(max = 120) String agreedName,
    @NotNull AgreedHow agreedHow,
    @Size(max = 20) String slipNumber,
    @NotBlank @Pattern(regexp = "[A-Za-z0-9-]{1,12}", message = "A bag number has only English letters and digits.") String bagNumber,
    @Min(1) @Max(20) int bagCount,
    @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
    @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude
) {
  public record Line(@NotNull UUID itemId, @Min(0) @Max(500) int quantity) {}
}
