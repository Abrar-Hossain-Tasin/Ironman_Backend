package com.ironman.dto.auth;

import com.ironman.config.NewPassword;
import jakarta.validation.constraints.NotBlank;

/** @param login the phone number or e-mail address that got the code */
public record ResetPasswordRequest(
    @NotBlank String login,
    @NotBlank String code,
    @NotBlank @NewPassword String newPassword
) {}
