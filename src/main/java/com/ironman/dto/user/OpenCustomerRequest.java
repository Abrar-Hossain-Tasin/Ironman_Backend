package com.ironman.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Somebody calls and has no account yet. A password comes later, with the code that proves the number. */
public record OpenCustomerRequest(@NotBlank @Size(max = 120) String fullName, @NotBlank String phone) {}
