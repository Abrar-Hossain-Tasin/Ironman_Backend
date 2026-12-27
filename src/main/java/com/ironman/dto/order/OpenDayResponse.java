package com.ironman.dto.order;

import java.time.LocalDate;

/** @param visits so many that no delivery man has yet */
public record OpenDayResponse(LocalDate day, long visits) {}
