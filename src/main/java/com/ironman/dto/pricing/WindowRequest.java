package com.ironman.dto.pricing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;

/**
 * A time in which the delivery men visit customers, the same every day.
 *
 * @param startsAt for example 10:00. Empty with endsAt: the hours stay
 */
public record WindowRequest(LocalTime startsAt, LocalTime endsAt, @Min(1) @Max(1000) int visits, boolean offered, @NotBlank @Size(max = 500) String reason) {}
