package com.ironman.dto.user;

import com.ironman.config.NewPassword;
import jakarta.validation.constraints.NotBlank;

public record ChangePasswordRequest(
    @NotBlank String currentPassword,
    @NotBlank @NewPassword String newPassword
) {}
