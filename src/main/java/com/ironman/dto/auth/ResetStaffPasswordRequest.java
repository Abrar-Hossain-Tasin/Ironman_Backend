package com.ironman.dto.auth;

import com.ironman.config.NewPassword;
import jakarta.validation.constraints.NotBlank;

public record ResetStaffPasswordRequest(
    @NotBlank @NewPassword String newPassword,
    @NotBlank String reason
) {}
