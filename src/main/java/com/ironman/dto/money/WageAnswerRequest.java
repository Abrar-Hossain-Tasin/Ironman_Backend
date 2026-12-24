package com.ironman.dto.money;

import jakarta.validation.constraints.Size;

/** "I got it", or "I did not get it" with some words. */
public record WageAnswerRequest(boolean received, @Size(max = 500) String note) {}
