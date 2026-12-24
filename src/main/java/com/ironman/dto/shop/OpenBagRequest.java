package com.ironman.dto.shop;

import com.ironman.dto.delivery.CountRequest;
import com.ironman.dto.order.OrderItemRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * The second count.
 *
 * @param lines every line of the order, also one with nothing
 * @param more  clothes of a kind that is not in the order
 */
public record OpenBagRequest(@NotEmpty List<CountRequest.@Valid Line> lines, List<@Valid OrderItemRequest> more) {}
