package com.ironman.dto.auth;

import com.ironman.config.SaysWhy;
import com.ironman.config.Right;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Admin-side update for a staff account. Contact data and roles can be changed; password
 * is set via the separate reset flow ({@code /admin/staff/{id}/reset-password}).
 */
public record UpdateStaffRequest(
    @NotBlank @Pattern(regexp = "(?s).*\\p{L}.*", message = "Please write a name, not only a number.") String fullName,
    @Email String email,
    String phone,
    /** All of them, "ironer", "owner", or the id of a role that the owner made. */
    @NotNull List<@NotBlank String> roles,
    /** Work only for this person, beside the roles. Only the owner changes it. Empty: as it is. */
    List<@NotNull Right> extraRights,
    boolean active,
    @SaysWhy String reason,
    /** Of the person who does it, only needed for the account of an admin. */
    String ownPassword
) {}
