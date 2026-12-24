package com.ironman.dto.auth;

import com.ironman.config.NewPassword;
import com.ironman.model.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Phone number or e-mail address, one is enough. A washer needs none of them, and no password. */
public record CreateStaffRequest(
    @NotBlank String fullName,
    @Email String email,
    String phone,
    @NewPassword String password,
    @NotNull UserRole role,
    String reason,
    /** Of the person who does it, only needed for the account of an admin. */
    String ownPassword
) {}
