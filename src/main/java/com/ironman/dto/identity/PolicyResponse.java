package com.ironman.dto.identity;

import java.time.LocalDate;

/** @param since the day of the last change. Everything empty: the policy stands as the pages bring it */
public record PolicyResponse(String english, String bangla, LocalDate since) {}
