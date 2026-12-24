package com.ironman.dto.order;

import com.ironman.model.Finish;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Pieces that get the same treatment. One shirt with a stain and three without are two lines. */
public record OrderItemRequest(
    @NotNull UUID clothingTypeId,
    @NotNull UUID serviceCategoryId,
    @Min(1) @Max(1000) int quantity,
    Finish finish,
    @Size(max = 300) String notes
) {}
