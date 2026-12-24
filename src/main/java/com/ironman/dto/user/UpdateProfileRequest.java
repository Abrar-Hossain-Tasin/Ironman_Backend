package com.ironman.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * @param phoneCode       from the SMS to the new number, if the number changes
 * @param currentPassword needed if the phone number or the e-mail address changes, because they sign in
 */
public record UpdateProfileRequest(
    @NotBlank String fullName,
    String phone,
    @Email String email,
    String profilePictureUrl,
    @Pattern(regexp = "bn|en") String language,
    String phoneCode,
    String currentPassword
) {}
