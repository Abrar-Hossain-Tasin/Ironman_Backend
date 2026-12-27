package com.ironman.dto.claim;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.Size;

public record AnswerRequest(@SaysWhy @Size(max = 1000) String text) {}
