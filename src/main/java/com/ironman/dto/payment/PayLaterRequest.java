package com.ironman.dto.payment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PayLaterRequest(@NotNull Boolean allowed, @NotBlank @Size(max = 300) String reason) {}
