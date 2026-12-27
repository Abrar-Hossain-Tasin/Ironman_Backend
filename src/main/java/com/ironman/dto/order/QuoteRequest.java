package com.ironman.dto.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/**
 * @param pickupDay if it is known, the answer has the earliest return day
 * @param useCredit false: the customer keeps the credits for a later order
 * @param sameDay   the clothes shall come back on the day of the pickup, for a higher price
 */
public record QuoteRequest(
    @Valid @NotEmpty @Size(max = 100) List<OrderItemRequest> items,
    String couponCode,
    LocalDate pickupDay,
    Boolean useCredit,
    Boolean sameDay
) {}
