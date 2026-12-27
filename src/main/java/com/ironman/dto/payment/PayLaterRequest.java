package com.ironman.dto.payment;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PayLaterRequest(@NotNull Boolean allowed, @SaysWhy @Size(max = 300) String reason) {}
