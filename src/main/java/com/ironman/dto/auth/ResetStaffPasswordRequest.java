package com.ironman.dto.auth;

import com.ironman.config.SaysWhy;
import com.ironman.config.NewPassword;
import jakarta.validation.constraints.NotBlank;

public record ResetStaffPasswordRequest(
    @NotBlank @NewPassword String newPassword,
    @SaysWhy String reason,
    /** Of the person who does it, only needed for the account of an admin. */
    String ownPassword
) {}
