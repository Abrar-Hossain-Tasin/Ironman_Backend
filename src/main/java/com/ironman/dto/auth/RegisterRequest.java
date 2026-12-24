package com.ironman.dto.auth;

import com.ironman.config.NewPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * @param code  from the SMS to this phone number
 * @param email may be empty
 */
public record RegisterRequest(
    @NotBlank String fullName,
    @NotBlank String phone,
    @NotBlank String code,
    @NotNull @NewPassword String password,
    @Email String email,
    String language
) {}
