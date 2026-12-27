package com.ironman.dto.order;

import com.ironman.dto.delivery.CountRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * How many pieces there really are.
 *
 * @param lines      every line of the order, also one with nothing
 * @param more       clothes of a kind that is not in the order. Only while the bag is closed
 * @param agreedName like the next two empty, as long as only the new total is asked
 * @param total      what the office told the customer
 */
public record CountChangeRequest(@NotNull List<CountRequest.@Valid Line> lines, List<@Valid OrderItemRequest> more, @Size(max = 120) String agreedName, BigDecimal total,
                                 @Size(max = 300) String reason) {}
