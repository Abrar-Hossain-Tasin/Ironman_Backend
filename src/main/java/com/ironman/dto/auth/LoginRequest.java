package com.ironman.dto.auth;

import jakarta.validation.constraints.NotBlank;

/** @param login phone number or e-mail address */
public record LoginRequest(
    @NotBlank String login,
    @NotBlank String password
) {}
