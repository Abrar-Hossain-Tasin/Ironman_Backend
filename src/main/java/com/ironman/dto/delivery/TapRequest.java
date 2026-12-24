package com.ironman.dto.delivery;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record TapRequest(@NotNull @Valid Tap tap) {}
