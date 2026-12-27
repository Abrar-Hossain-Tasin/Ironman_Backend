package com.ironman.dto.auth;

import com.ironman.config.NewPassword;
import com.ironman.config.Right;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** Phone number or e-mail address, one is enough. A washer without a password has no screen, and needs none of them. */
public record CreateStaffRequest(
    @NotBlank @Pattern(regexp = "(?s).*\\p{L}.*", message = "Please write a name, not only a number.") String fullName,
    @Email String email,
    String phone,
    @NewPassword String password,
    /** "ironer", "owner", or the id of a role that the owner made. */
    @NotNull List<@NotBlank String> roles,
    /** Work only for this person, beside the roles. Only the owner gives it. */
    List<@NotNull Right> extraRights,
    String reason,
    /** Of the person who does it, only needed for the account of an admin. */
    String ownPassword
) {}
