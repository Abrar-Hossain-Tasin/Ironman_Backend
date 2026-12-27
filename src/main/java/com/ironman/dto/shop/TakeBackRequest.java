package com.ironman.dto.shop;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** @param fewer true: the packer has read that more bags went out, and says that this is right all the same */
public record TakeBackRequest(@Min(1) @Max(20) int bagCount, Boolean fewer) {}
