package com.ironman.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The office has heard or typed the name of a customer wrong. */
public record RenameRequest(
    @NotBlank @Size(max = 120) @Pattern(regexp = "(?s).*\\p{L}.*", message = "Please write a name, not only a number.") String fullName,
    @NotBlank @Size(max = 300) String reason
) {}
