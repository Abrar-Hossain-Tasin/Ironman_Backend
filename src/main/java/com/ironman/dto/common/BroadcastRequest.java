package com.ironman.dto.common;

import jakarta.validation.constraints.NotBlank;

public record BroadcastRequest(
    @NotBlank String title,
    @NotBlank String body,
    /** Empty: everybody. */
    String role
) {}
