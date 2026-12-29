package com.ironman.dto.location;

import com.ironman.model.GapReason;
import jakarta.validation.constraints.NotNull;

/** The phone gives no place any more, and says why. */
public record BlockedRequest(@NotNull GapReason reason) {}
