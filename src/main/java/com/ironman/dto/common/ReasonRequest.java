package com.ironman.dto.common;

import jakarta.validation.constraints.NotBlank;

public record ReasonRequest(@NotBlank String reason) {}
