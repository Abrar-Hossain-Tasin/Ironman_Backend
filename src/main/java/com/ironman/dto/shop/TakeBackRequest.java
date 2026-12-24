package com.ironman.dto.shop;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record TakeBackRequest(@Min(1) @Max(20) int bagCount) {}
