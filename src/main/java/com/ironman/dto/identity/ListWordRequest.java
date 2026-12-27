package com.ironman.dto.identity;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param offered whether it can be chosen */
public record ListWordRequest(@NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 60) String nameBn, boolean offered,
                              @Min(0) @Max(1000) int displayOrder, @SaysWhy @Size(max = 500) String reason) {}
