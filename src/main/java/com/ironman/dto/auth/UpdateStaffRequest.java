package com.ironman.dto.auth;

import com.ironman.model.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Admin-side update for a staff account. Contact data and role can be changed; password
 * is set via the separate reset flow ({@code /admin/staff/{id}/reset-password}).
 */
public record UpdateStaffRequest(
    @NotBlank String fullName,
    @Email String email,
    String phone,
    @NotNull UserRole role,
    boolean active,
    @NotBlank String reason,
    /** Of the person who does it, only needed for the account of an admin. */
    String ownPassword
) {}
