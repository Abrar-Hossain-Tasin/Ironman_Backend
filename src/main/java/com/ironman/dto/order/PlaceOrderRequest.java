package com.ironman.dto.order;

import com.ironman.model.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param total     what the customer saw before the last button. Nobody books for another price without knowing it
 * @param useCredit false: the customer keeps the credits for a later order
 * @param key       made by the page for this one booking. If its answer got lost, the next try brings the same key and finds the order
 */
public record PlaceOrderRequest(
    @NotNull UUID pickupAddressId,
    @NotNull UUID deliveryAddressId,
    @NotNull LocalDate pickupDay,
    @NotNull Integer pickupWindowId,
    @NotNull LocalDate returnDay,
    @NotNull Integer returnWindowId,
    @Size(max = 1000) String specialInstructions,
    PaymentMethod paymentMethod,
    String couponCode,
    @Valid @NotEmpty @Size(max = 100) List<OrderItemRequest> items,
    @NotNull BigDecimal total,
    Boolean useCredit,
    UUID key
) {}
