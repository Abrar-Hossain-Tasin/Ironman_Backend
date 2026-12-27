package com.ironman.dto.location;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record PlaceKeyRequest(@NotNull UUID orderId) {}
