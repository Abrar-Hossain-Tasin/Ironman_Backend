package com.ironman.dto.auth;

import jakarta.validation.constraints.NotBlank;

/** @param language of the SMS, bn or en */
public record PhoneCodeRequest(
    @NotBlank String phone,
    String language
) {}
