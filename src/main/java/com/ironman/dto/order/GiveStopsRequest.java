package com.ironman.dto.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Several visits at once, for example all of somebody who is ill. */
public record GiveStopsRequest(
    @NotEmpty @Size(max = 200) List<@NotNull UUID> stopIds,
    @NotNull UUID deliveryManId,
    @NotBlank @Size(max = 300) String reason
) {}
