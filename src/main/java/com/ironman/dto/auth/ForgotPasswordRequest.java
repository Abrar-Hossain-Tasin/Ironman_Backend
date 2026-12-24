package com.ironman.dto.auth;

import jakarta.validation.constraints.NotBlank;

/** @param login phone number or e-mail address */
public record ForgotPasswordRequest(@NotBlank String login) {}
