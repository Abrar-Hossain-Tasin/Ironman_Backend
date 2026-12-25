package com.ironman.dto.order;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** @param total what the customer has seen. Only needed with a yes */
public record StopAnswerRequest(@NotNull Boolean yes, BigDecimal total) {}
