package com.ironman.dto.user;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record LanguageRequest(@NotNull @Pattern(regexp = "bn|en") String language) {}
