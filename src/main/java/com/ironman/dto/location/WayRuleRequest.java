package com.ironman.dto.location;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;

/** @param standingMinutes who stays in one place for so long stands in the list */
public record WayRuleRequest(
    @NotNull Boolean customersSee,
    @NotNull Boolean following,
    @NotNull LocalTime from,
    @NotNull LocalTime until,
    @NotNull @Min(5) @Max(240) Integer standingMinutes,
    @SaysWhy @Size(max = 500) String reason) {}
