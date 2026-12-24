package com.ironman.dto.order;

import jakarta.validation.constraints.NotNull;

/** The answer to a question about a stain. */
public record AnswerRequest(@NotNull Boolean yes) {}
